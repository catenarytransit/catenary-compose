//! Native state for the Spruce map feed. No Android dependencies in the engine.
mod presentation;
mod trajectories;
mod vehicles;

use jni::{objects::{JObject, JString}, sys::{jlong, jstring}, JNIEnv};
use serde_json::{json, Value};
use std::{panic::{catch_unwind, AssertUnwindSafe}, sync::{Mutex, OnceLock}};

#[derive(Default)]
struct Engine {
    vehicles: vehicles::Vehicles,
    trajectories: trajectories::Trajectories,
}

impl Engine {
    fn call(&mut self, op: &str, payload: &str, now: i64) -> Result<Value, String> {
        let mut data: Value = serde_json::from_str(payload).map_err(|e| e.to_string())?;
        match op {
            "ingest" => {
                let kind = data["type"].as_str().unwrap_or("").to_owned();
                match kind.as_str() {
                    "map_update" => {
                        let chateaus = if data["map_update"].is_object() {
                            data["map_update"]["chateaus"].take()
                        } else { data["chateaus"].take() };
                        Ok(json!({"type":kind,"changed":self.vehicles.ingest(chateaus)}))
                    }
                    "buffer" => {
                        self.trajectories.ingest(data, now);
                        Ok(json!({"type":kind}))
                    }
                    _ => Ok(json!({"type":kind,"message":data["message"]})),
                }
            }
            "map_subscription" => {
                self.vehicles.subscribe(data)?;
                Ok(json!(true))
            }
            "trajectory_subscription" => {
                self.trajectories.subscribe(data)?;
                Ok(json!(true))
            }
            "clear_trajectories" => {
                self.trajectories = Default::default();
                Ok(json!(true))
            }
            "clear" => {
                *self = Self::default();
                Ok(json!(true))
            }
            "render_vehicles" => Ok(self.vehicles.render(&data)),
            "route_demands" => Ok(self.vehicles.route_demands(&data)),
            "render_trajectories" => Ok(self.trajectories.render(now)),
            _ => Err(format!("unknown realtime operation: {op}")),
        }
    }
}

static ENGINE: OnceLock<Mutex<Engine>> = OnceLock::new();

// One call per frame or websocket message, never one call per vehicle/vertex.
// Convert Java exceptions to normal Kotlin exceptions; no Rust unwind crosses JNI.
#[no_mangle]
pub extern "system" fn Java_com_catenarymaps_catenary_NativeRealtime_nativeCall(
    mut env: JNIEnv<'_>, _this: JObject<'_>, op: JString<'_>,
    payload: JString<'_>, now: jlong,
) -> jstring {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<jstring, String> {
        let op: String = env.get_string(&op).map_err(|e| e.to_string())?.into();
        let payload: String = env.get_string(&payload).map_err(|e| e.to_string())?.into();
        let value = ENGINE.get_or_init(Default::default).lock()
            .map_err(|_| "native realtime engine lock poisoned".to_owned())?
            .call(&op, &payload, now)?;
        let result = serde_json::to_string(&value).map_err(|e| e.to_string())?;
        Ok(env.new_string(result).map_err(|e| e.to_string())?.into_raw())
    }));
    match result {
        Ok(Ok(value)) => value,
        Ok(Err(error)) => {
            let _ = env.throw_new("java/lang/IllegalStateException", error);
            std::ptr::null_mut()
        }
        Err(_) => {
            let _ = env.throw_new("java/lang/IllegalStateException", "native realtime engine panicked");
            std::ptr::null_mut()
        }
    }
}
