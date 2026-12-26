//! Separate JNI entry points: the matcher never acquires the realtime engine
//! mutex, serializes JSON, or copies route geometry on each GPS update.
use crate::trip_location::{Marker, Point, TripMatcher};
use jni::{
    objects::{JDoubleArray, JObject},
    sys::{jdouble, jdoubleArray, jint, jlong},
    JNIEnv,
};
use std::{
    collections::HashMap,
    panic::{catch_unwind, AssertUnwindSafe},
    sync::{atomic::{AtomicI64, Ordering}, Arc, Mutex, OnceLock},
};

static MATCHERS: OnceLock<Mutex<HashMap<jlong, Arc<TripMatcher>>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);

fn matchers() -> &'static Mutex<HashMap<jlong, Arc<TripMatcher>>> {
    MATCHERS.get_or_init(Default::default)
}

fn points(env: &JNIEnv<'_>, array: &JDoubleArray<'_>) -> Result<Vec<Option<Point>>, String> {
    let length = env.get_array_length(array).map_err(|e| e.to_string())? as usize;
    if length % 2 != 0 {
        return Err("trip coordinates must be latitude/longitude pairs".into());
    }
    let mut values = vec![0.0; length];
    env.get_double_array_region(array, 0, &mut values).map_err(|e| e.to_string())?;
    Ok(values.chunks_exact(2).map(|p| Point::new(p[0], p[1])).collect())
}

fn finish<T>(env: &mut JNIEnv<'_>, result: std::thread::Result<Result<T, String>>, fallback: T) -> T {
    match result {
        Ok(Ok(value)) => value,
        Ok(Err(message)) => {
            let _ = env.throw_new("java/lang/IllegalStateException", message);
            fallback
        }
        Err(_) => {
            let _ = env.throw_new("java/lang/IllegalStateException", "native trip location matcher panicked");
            fallback
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_catenarymaps_catenary_NativeRealtime_nativeCreateTripMatcher(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    shape: JDoubleArray<'_>,
    stops: JDoubleArray<'_>,
) -> jlong {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<jlong, String> {
        let Some(shape) = points(&env, &shape)?.into_iter().collect::<Option<Vec<_>>>() else {
            return Ok(0);
        };
        let stops = points(&env, &stops)?;
        let Some(matcher) = TripMatcher::new(&shape, &stops) else {
            return Ok(0);
        };
        let id = NEXT_ID.fetch_add(1, Ordering::Relaxed);
        matchers().lock().map_err(|_| "trip matcher registry poisoned".to_owned())?
            .insert(id, Arc::new(matcher));
        Ok(id)
    }));
    finish(&mut env, result, 0)
}

#[no_mangle]
pub extern "system" fn Java_com_catenarymaps_catenary_NativeRealtime_nativeLocateTripUser(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    id: jlong,
    lat: jdouble,
    lon: jdouble,
    route_type: jint,
) -> jdoubleArray {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<jdoubleArray, String> {
        // Keep the index alive even if its owner closes concurrently. Drop
        // the registry lock before doing any geometry work.
        let matcher = matchers().lock().map_err(|_| "trip matcher registry poisoned".to_owned())?
            .get(&id).cloned();
        let marker = matcher.and_then(|matcher| Point::new(lat, lon)
            .and_then(|point| matcher.locate(point, route_type)));
        let values = match marker {
            Some(Marker::AtStop(index)) => [index as f64, -1.0],
            Some(Marker::Between { index, progress }) => [index as f64, progress],
            None => return Ok(std::ptr::null_mut()),
        };
        let array = env.new_double_array(2).map_err(|e| e.to_string())?;
        env.set_double_array_region(&array, 0, &values).map_err(|e| e.to_string())?;
        Ok(array.into_raw())
    }));
    finish(&mut env, result, std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_catenarymaps_catenary_NativeRealtime_nativeReleaseTripMatcher(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    id: jlong,
) {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<(), String> {
        // Release the allocation outside the mutex, too.
        let matcher = matchers().lock().map_err(|_| "trip matcher registry poisoned".to_owned())?
            .remove(&id);
        drop(matcher);
        Ok(())
    }));
    finish(&mut env, result, ());
}
