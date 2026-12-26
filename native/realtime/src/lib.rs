//! Native state for the Spruce map feed. No Android dependencies in the engine.
mod presentation;
mod trajectories;
mod trip_location;
mod trip_location_jni;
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
            "reset_map_connection" => {
                self.vehicles.reset_connection();
                Ok(json!(true))
            }
            "selected_journey_vehicles" => self.vehicles.selected_journey_vehicles(data),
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

// Contract fixture based on catenary-backend Spruce ServerMessage, AspenisedVehiclePositionOutput,
// CatenaryRtVehiclePosition, and Pasque TrajectoryWrapper. Unknown backend fields are ignored.
#[cfg(test)]
mod backend_contract {
    use super::*;
    #[test]
    fn spruce_top_level_map_and_pasques_buffer() {
        let mut engine=Engine::default();
        engine.call("map_subscription",r#"{"categories":["bus"],"bounds_input":{"level12":{"min_x":0,"max_x":4095,"min_y":0,"max_y":4095}}}"#,1000).unwrap();
        let message=json!({"type":"map_update","chateaus":{"test":{"categories":{"bus":{
            "vehicle_positions":{"123":{"456":{"vehicle-1":{
                "trip":{"trip_id":"trip","route_id":"r","direction_id":0,"schedule_relationship":0,"start_date":"20261207","delay":-90},
                "vehicle":{"id":"v","label":"123","license_plate":null,"wheelchair_accessible":1},
                "position":{"latitude":34.0,"longitude":-118.0,"bearing":90.0,"speed":10.0,"odometer":null},
                "timestamp":1796659200u64,"route_type":3,"current_stop_sequence":1,"current_status":2,
                "congestion_level":null,"occupancy_status":2,"occupancy_percentage":50
            }}}},
            "last_updated_time_ms":1796659200000u64,"replaces_all":true,"z_level":12,"list_of_agency_ids":["a"]
        },"metro":null,"rail":null,"coach":null,"other":null}}}});
        assert_eq!(engine.call("ingest",&message.to_string(),1000).unwrap()["changed"],true);
        let frame=engine.call("render_vehicles","{}",1000).unwrap();
        assert_eq!(frame["bus"][0]["coordinates"],json!([-118.0,34.0]));
        assert_eq!(frame["bus"][0]["properties"]["timestamp"],1796659200u64);
        assert_eq!(frame["bus"][0]["properties"]["delay_label"],"-1m");
        let selected = json!([
            {"chateau":"test","trip_id":"trip","route_id":"r","start_date":"20261207"},
            {"chateau":"test","trip_id":"trip","route_id":"r","start_date":"20261206"},
            {"chateau":"other","trip_id":"trip"},
            {"chateau":"test","trip_id":"another"}
        ]);
        let matches = engine.call("selected_journey_vehicles", &selected.to_string(), 1000).unwrap();
        assert_eq!(matches[0]["key"], "vehicle-1");
        assert_eq!(matches[0]["vehicle"]["position"]["latitude"], 34.0);
        assert!(matches[1].is_null());
        assert!(matches[2].is_null());
        assert!(matches[3].is_null());
        engine.call("trajectory_subscription",r#"{"bbox":[-120.0,30.0,-110.0,40.0],"zoom":10,"modes":["rail"],"client_reference":"trajectories_layer"}"#,1000).unwrap();
        let message=json!({"type":"buffer","timestamp":1000,"client_reference":"trajectories_layer","chateau":"test","chunk_index":0,"total_chunks":1,"content":[{
            "source":"test","timestamp":1000,"client_reference":"trajectories_layer","content":{
                "unique_trip_id":"test_trip","chateau_id":"test","trip_id":"trip","route_id":"r","start_time":null,"start_date":"20261207",
                "display_name":"R","mode":"rail","color":null,"text_color":null,"route_short_name":"R","route_long_name":null,"trip_short_name":null,
                "route_type":2,"distance":1000.0,"real_time":true,"segments":[{"from_stop_index":0,"to_stop_index":1,"coordinates":[[-118.0,34.0],[-117.0,34.0]]}],
                "stops":[{"name":"A","stop_id":"a","lat":34.0,"lon":-118.0,"track":null,"modes":["rail"],"arrival":"1970-01-01T00:00:01Z","departure":"1970-01-01T00:00:01Z"},
                {"name":"B","stop_id":"b","lat":34.0,"lon":-117.0,"track":null,"modes":["rail"],"arrival":"1970-01-01T00:01:01Z","departure":"1970-01-01T00:01:01Z"}]
            }
        }]});
        engine.call("ingest",&message.to_string(),1000).unwrap();
        let frame=engine.call("render_trajectories","{}",31000).unwrap();
        assert_eq!(frame["rail"][0]["coordinates"],json!([-117.5,34.0]));
    }
}

