use std::collections::{BTreeMap, BTreeSet, HashMap};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use crate::presentation::{self as ui, Props};

const CATEGORIES: [&str; 5] = ["bus","coach","metro","rail","other"];
type Tile = BTreeMap<String, Vehicle>;
type Tiles = BTreeMap<(u32,u32),Tile>;
#[derive(Debug, Deserialize, Serialize)]
struct Position { latitude: f64, longitude: f64, bearing: Option<f64>, speed: Option<f64> }
#[derive(Debug, Deserialize, Serialize)]
struct Vehicle {
    position: Option<Position>, vehicle: Option<Value>, trip: Option<Value>,
    route_type: i16, timestamp: Option<u64>, occupancy_status: Option<u8>,
}
impl Vehicle {
    fn route(&self) -> Option<&str> { self.trip.as_ref()?.get("route_id")?.as_str() }
}
#[derive(Deserialize)]
struct Payload {
    vehicle_positions: Option<BTreeMap<String,BTreeMap<String,Tile>>>,
    last_updated_time_ms: u64, replaces_all: bool, z_level: u8,
}
#[derive(Deserialize)]
struct Bounds { min_x:u32,max_x:u32,min_y:u32,max_y:u32 }
impl Bounds {
    fn contains(&self,x:u32,y:u32)->bool {
        (self.min_x..=self.max_x).contains(&x) && (self.min_y..=self.max_y).contains(&y)
    }
}
#[derive(Deserialize)]
struct Subscription { categories: BTreeSet<String>, bounds_input:BTreeMap<String,Bounds> }
impl Subscription {
    fn allows(&self, category:&str, z:u8, x:u32,y:u32)->bool {
        self.categories.contains(category) &&
            self.bounds_input.get(&format!("level{z}")).is_some_and(|b| b.contains(x,y))
    }
}
struct Group { stamp:u64, zoom:u8, tiles:Tiles }

/// The wire contract from Spruce PR #344. Null fields are valid.
#[derive(Default, Deserialize, PartialEq, Eq)]
struct RouteMetadata {
    short_name: Option<String>,
    long_name: Option<String>,
    color: Option<String>,
    text_color: Option<String>,
}

struct RouteStyle {
    metadata: RouteMetadata,
    color: String,
    text_color: String,
    contrast: (String, String, String),
}

fn map_color(raw: Option<&str>, fallback: &str) -> String {
    let Some(raw) = raw else { return fallback.into(); };
    let raw = raw.trim();
    let hex = raw.strip_prefix('#').unwrap_or(raw);
    if hex.len() == 6 && hex.bytes().all(|b| b.is_ascii_hexdigit()) {
        format!("#{hex}")
    } else {
        fallback.into()
    }
}

impl From<RouteMetadata> for RouteStyle {
    fn from(metadata: RouteMetadata) -> Self {
        let color = map_color(metadata.color.as_deref(), "#aaaaaa");
        let text_color = map_color(metadata.text_color.as_deref(), "#000000");
        let contrast = ui::colors(&color);
        Self { metadata, color, text_color, contrast }
    }
}

impl Default for RouteStyle {
    fn default() -> Self { RouteMetadata::default().into() }
}

#[derive(Default)]
pub struct Vehicles {
    groups:BTreeMap<(String,String),Group>,
    subscription:Option<Subscription>,
    // Connection-scoped cache. Spruce can omit unchanged metadata on any
    // subsequent frame, so never evict entries locally while subscribed.
    routes: HashMap<String, HashMap<String, RouteStyle>>,
    fallback: RouteStyle,
}
impl Vehicles {
    pub fn subscribe(&mut self,data:Value)->Result<(),String> {
        let sub:Subscription=serde_json::from_value(data).map_err(|e|e.to_string())?;
        self.groups.retain(|(cat,_),g| {
            g.tiles.retain(|&(x,y),_| sub.allows(cat,g.zoom,x,y));
            !g.tiles.is_empty()
        });
        if sub.categories.is_empty() {
            self.routes.clear();
        }
        self.subscription=Some(sub);
        Ok(())
    }

    /// The new socket will send complete metadata for its initial visible routes.
    /// Drop old tiles/timestamps as well: a new upstream snapshot may be older.
    pub fn reset_connection(&mut self) {
        self.groups.clear();
        self.routes.clear();
    }

    fn ingest_route_metadata(
        routes: &mut HashMap<String, HashMap<String, RouteStyle>>,
        chateau: &str,
        delta: &Value,
    ) -> bool {
        let Some(delta) = delta.as_object() else { return false; };
        if delta.is_empty() { return false; }
        let cache = routes.entry(chateau.to_owned()).or_default();
        let mut changed = false;
        for (id, value) in delta {
            if value.is_null() {
                changed |= cache.remove(id).is_some();
                continue;
            }
            let Ok(metadata) = serde_json::from_value::<RouteMetadata>(value.clone()) else {
                continue;
            };
            if cache.get(id).is_some_and(|old| old.metadata == metadata) {
                continue;
            }
            cache.insert(id.clone(), metadata.into());
            changed = true;
        }
        if cache.is_empty() { routes.remove(chateau); }
        changed
    }

    pub fn ingest(&mut self,chateaus:Value)->bool {
        let Some(chateaus)=chateaus.as_object() else {return false};
        let Some(sub)=&self.subscription else {return false};
        if sub.categories.is_empty() { return false; }
        let mut changed=false;
        for (chateau,value) in chateaus {
            // Metadata-only messages have null categories. Apply metadata first
            // so a first vehicle frame already has its colours and labels.
            changed |= Self::ingest_route_metadata(&mut self.routes, chateau, &value["route_metadata"]);
            let Some(categories)=value["categories"].as_object() else {continue};
            for (cat,value) in categories {
                if !CATEGORIES.contains(&cat.as_str()) || !sub.categories.contains(cat) || value.is_null() {continue}
                let Ok(payload)=serde_json::from_value::<Payload>(value.clone()) else {continue};
                let key=(cat.clone(),chateau.clone());
                let g=self.groups.entry(key.clone()).or_insert_with(||Group{
                    stamp:0,zoom:payload.z_level,tiles:Default::default()
                });
                if payload.last_updated_time_ms<g.stamp {continue}
                if payload.replaces_all || g.zoom!=payload.z_level {g.tiles.clear();}
                g.stamp=payload.last_updated_time_ms;
                g.zoom=payload.z_level;
                if let Some(tiles)=payload.vehicle_positions {
                    for (x,ys) in tiles {for (y,vehicles) in ys {
                        let (Ok(x),Ok(y))=(x.parse::<u32>(),y.parse::<u32>()) else {continue};
                        if !sub.allows(cat,g.zoom,x,y) {continue}
                        if vehicles.is_empty() {g.tiles.remove(&(x,y));}
                        else {g.tiles.insert((x,y),vehicles);}
                    }}
                }
                if g.tiles.is_empty() {self.groups.remove(&key);}
                changed=true;
            }
        }
        changed
    }

    fn dedup(g:&Group)->Vec<(&str,&Vehicle)> {
        // Expected linear-time deduplication, with deterministic tile traversal
        // order instead of randomized HashMap iteration in the output frame.
        let mut indices = HashMap::<&str, usize>::new();
        let mut unique = Vec::<(&str, &Vehicle)>::new();
        for tile in g.tiles.values() {for (id,v) in tile {
            if let Some(&i) = indices.get(id.as_str()) {
                if v.timestamp >= unique[i].1.timestamp {
                    unique[i].1 = v;
                }
            } else {
                indices.insert(id.as_str(), unique.len());
                unique.push((id.as_str(), v));
            }
        }}
        unique
    }


    /// Match the selected journey's exact trip and supplied run identity. As in
    /// the former Kotlin fallback, choose the newest valid position across categories.
    /// Only the matched vehicle records cross JNI, in the same order as the requests.
    pub fn selected_journey_vehicles(&self, identities: Value) -> Result<Value, String> {
        #[derive(Deserialize)]
        struct Identity {
            chateau: String,
            trip_id: String,
            route_id: Option<String>,
            start_date: Option<String>,
            start_time: Option<String>,
        }
        let identities: Vec<Identity> = serde_json::from_value(identities)
            .map_err(|e| e.to_string())?;
        let matches: Vec<Value> = identities.iter().map(|identity| {
            let mut best: Option<(&str, &Vehicle)> = None;
            for ((_, chateau), group) in &self.groups {
                if chateau != &identity.chateau { continue; }
                for tile in group.tiles.values() {
                    for (key, vehicle) in tile {
                        let (Some(trip), Some(pos)) = (&vehicle.trip, &vehicle.position) else { continue; };
                        if trip["trip_id"].as_str() != Some(identity.trip_id.as_str()) ||
                            identity.route_id.as_deref().is_some_and(|v| trip["route_id"].as_str() != Some(v)) ||
                            identity.start_date.as_deref().is_some_and(|v| trip["start_date"].as_str() != Some(v)) ||
                            identity.start_time.as_deref().is_some_and(|v| trip["start_time"].as_str() != Some(v)) ||
                            !pos.latitude.is_finite() || !pos.longitude.is_finite() ||
                            pos.latitude.abs() > 90. || pos.longitude.abs() > 180. { continue; }
                        if best.is_none_or(|(_, old)| vehicle.timestamp > old.timestamp) {
                            best = Some((key.as_str(), vehicle));
                        }
                    }
                }
            }
            best.map(|(key, vehicle)| json!({"key": key, "vehicle": vehicle})).unwrap_or(Value::Null)
        }).collect();
        Ok(json!(matches))
    }

    pub fn render(&self,options:&Value)->Value {
        let mut result:BTreeMap<&str,Vec<Value>>=CATEGORIES.into_iter().map(|c|(c,Vec::new())).collect();
        let dark=options["dark"].as_bool().unwrap_or(false);
        let us=options["usUnits"].as_bool().unwrap_or(false);
        let decimal=options["decimal"].as_str().unwrap_or(".");
        let zero=options["zero"].as_str().and_then(|s|s.chars().next()).unwrap_or('0');
        for ((cat,chateau),g) in &self.groups {
            let out=result.get_mut(cat.as_str()).expect("known category");
            let cache = self.routes.get(chateau);
            for (id,v) in Self::dedup(g) {
                let Some(pos)=&v.position else {continue};
                if !pos.longitude.is_finite() || !pos.latitude.is_finite() ||
                    pos.longitude.abs()>180. || pos.latitude.abs()>90. {continue}
                let trip=v.trip.as_ref().unwrap_or(&Value::Null);
                let vehicle=v.vehicle.as_ref().unwrap_or(&Value::Null);
                let label=vehicle["label"].as_str().filter(|s|!s.trim().is_empty()).or(vehicle["id"].as_str()).unwrap_or("");
                let label=if chateau=="new-south-wales" && label.contains(" to ") {vehicle["id"].as_str().unwrap_or("")} else {label};
                let route = v.route().and_then(|id| cache.and_then(|cache| cache.get(id)))
                    .unwrap_or(&self.fallback);
                let color = route.color.as_str();
                let text_color = route.text_color.as_str();
                let colors = &route.contrast;
                let (tag,headsign)=ui::route_labels(chateau,v.route(),route.metadata.short_name.as_deref(),route.metadata.long_name.as_deref(),trip["trip_headsign"].as_str());
                let trip_label=trip["trip_short_name"].as_str().filter(|s|!s.is_empty()).map(str::to_owned)
                    .unwrap_or_else(||trip["trip_id"].as_str().unwrap_or("").split('_').nth(1).unwrap_or("").chars().filter(char::is_ascii_digit).collect());
                let speed=pos.speed.filter(|s|s.is_finite()).map(|s| {
                    let n=format!("{:.1}",f64::from(s as f32)*if us {2.23694} else {3.6});
                    let n=n.replace('.',decimal);
                    let n:String=n.chars().map(|c| if c.is_ascii_digit() {char::from_u32(zero as u32+c as u32-'0' as u32).unwrap_or(c)}else{c}).collect();
                    format!("{n} {}",if us {"mph"}else{"km/h"})
                }).unwrap_or_default();
                let delay=trip["delay"].as_i64();
                let delay_label=delay.map(|s| {
                    let m=s.unsigned_abs()/60;
                    format!("{}{}{}m",if s<0 {"-"}else{"+"},if m>=60 {format!("{}h",m/60)}else{String::new()},m%60)
                }).unwrap_or_default();
                let fid=ui::java_id(chateau,id);
                let mut p:Props=serde_json::from_value(json!({
                    "vehicleIdLabel":label.replace("ineo-tram:","").replace("ineo-bus:",""),
                    "speed":speed,"color":color,"chateau":chateau,"route_type":v.route_type,
                    "tripIdLabel":trip_label,"has_bearing":pos.bearing.is_some(),"maptag":tag,
                    "headsign":headsign,"rtid":id,"text_color":text_color,
                    "crowd_symbol":ui::occupancy(v.occupancy_status.map(i64::from)),"delay_label":delay_label,"id":fid,
                })).expect("object");
                if dark {ui::put(&mut p,"contrastdarkmode",colors.0.clone());ui::put(&mut p,"contrastdarkmodebearing",colors.1.clone());}
                else {ui::put(&mut p,"contrastlightmode",colors.2.clone());}
                for key in ["trip_short_name","trip_id","start_time","start_date","delay"] {ui::copy(&mut p,key,&trip[key]);}
                if let Some(name) = &route.metadata.short_name { ui::put(&mut p, "route_short_name", name.as_str()); }
                if let Some(name) = &route.metadata.long_name { ui::put(&mut p, "route_long_name", name.as_str()); }
                ui::copy(&mut p,"routeId",&trip["route_id"]);
                if let Some(b)=pos.bearing {ui::put(&mut p,"bearing",b);}
                if let Some(t)=v.timestamp {ui::put(&mut p,"timestamp",t);}
                if let Some(o)=v.occupancy_status {ui::put(&mut p,"occupancy_status",o);}
                out.push(ui::point(fid,[pos.longitude,pos.latitude],p));
            }
        }
        json!(result)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn subscribe(v:&mut Vehicles,cats:Value,max:u32) {
        v.subscribe(json!({"categories":cats,"bounds_input":{"level12":{"min_x":0,"max_x":max,"min_y":0,"max_y":max}}})).unwrap();
    }
    fn update(v:&mut Vehicles,positions:Value,replace:bool,stamp:u64) {
        assert!(v.ingest(json!({"a":{"categories":{"bus":{"vehicle_positions":positions,
            "last_updated_time_ms":stamp,"replaces_all":replace,"z_level":12,"list_of_agency_ids":["agency"]}}}})));
    }
    fn vehicle(t:u64)->Value {json!({"route_type":3,"timestamp":t,"position":{"latitude":1.,"longitude":2.},"trip":{"route_id":"r"}})}
    #[test]
    fn tile_replacement_null_and_dedup() {
        let mut v=Vehicles::default();subscribe(&mut v,json!(["bus"]),10);
        update(&mut v,json!({"1":{"1":{"id":vehicle(1)}}}),true,1);
        update(&mut v,json!({"2":{"2":{"id":vehicle(2)}}}),false,1);
        let frame=v.render(&json!({}));
        assert_eq!(frame["bus"].as_array().unwrap().len(),1);
        assert_eq!(frame["bus"][0]["properties"]["timestamp"],2);
        update(&mut v,Value::Null,false,1);
        assert_eq!(v.render(&json!({}))["bus"].as_array().unwrap().len(),1);
        subscribe(&mut v,json!(["bus"]),1);
        assert_eq!(v.render(&json!({}))["bus"][0]["properties"]["timestamp"],1);
        update(&mut v,Value::Null,true,2);
        assert!(v.groups.is_empty());
        subscribe(&mut v,json!([]),10);
        assert!(v.groups.is_empty());
    }
}

#[cfg(test)]
mod route_metadata_tests {
    use super::*;

    fn subscription(v: &mut Vehicles, min: u32, max: u32) {
        v.subscribe(json!({"categories":["bus"],"bounds_input":{
            "level12":{"min_x":min,"max_x":max,"min_y":min,"max_y":max}
        }})).unwrap();
    }

    fn update(v: &mut Vehicles, chateau: &str, metadata: Value, stamp: u64) -> bool {
        v.ingest(json!({(chateau): {
            "route_metadata": metadata,
            "categories":{"bus":{
                "vehicle_positions":{"1":{"1":{"vehicle":{
                    "route_type":3,"timestamp":stamp,"position":{"latitude":1.0,"longitude":2.0},
                    "trip":{"route_id":"r"}
                }}}},
                "last_updated_time_ms":stamp,"replaces_all":true,"z_level":12
            }}
        }}))
    }

    fn props(v: &Vehicles) -> Value {
        v.render(&json!({}))["bus"][0]["properties"].clone()
    }

    #[test]
    fn first_frame_delta_and_null_invalidation() {
        let mut v = Vehicles::default();
        subscription(&mut v, 0, 10);
        let style = json!({"r":{"color":"#ff0000","text_color":"#ffffff","short_name":"42","long_name":"Downtown","route_type":3}});
        assert!(update(&mut v, "a", style.clone(), 1));
        assert_eq!(props(&v)["color"], "#ff0000");
        assert_eq!(props(&v)["route_short_name"], "42");
        assert!(!v.ingest(json!({"a":{"categories":null,"route_metadata":style}})));
        assert!(v.ingest(json!({"a":{"categories":null,"route_metadata":{"r":{"color":"00ff00","short_name":"43"}}}})));
        assert_eq!(props(&v)["color"], "#00ff00");
        assert_eq!(props(&v)["route_short_name"], "43");
        assert!(v.ingest(json!({"a":{"categories":null,"route_metadata":{"r":null}}})));
        assert_eq!(props(&v)["color"], "#aaaaaa");
        assert!(props(&v)["route_short_name"].is_null());
        assert!(!v.ingest(json!({"a":{"categories":null,"route_metadata":{"r":null}}})));
    }

    #[test]
    fn cache_survives_panning_and_is_scoped_by_chateau_and_connection() {
        let mut v = Vehicles::default();
        subscription(&mut v, 0, 10);
        update(&mut v, "a", json!({"r":{"color":"#ff0000"}}), 5);
        update(&mut v, "b", json!({"r":{"color":"#0000ff"}}), 5);
        let frame = v.render(&json!({}));
        assert_eq!(frame["bus"][0]["properties"]["color"], "#ff0000");
        assert_eq!(frame["bus"][1]["properties"]["color"], "#0000ff");
        subscription(&mut v, 2, 10);
        assert!(v.render(&json!({}))["bus"].as_array().unwrap().is_empty());
        subscription(&mut v, 0, 10);
        update(&mut v, "a", Value::Null, 6);
        assert_eq!(props(&v)["color"], "#ff0000");
        v.reset_connection();
        update(&mut v, "a", Value::Null, 1);
        assert_eq!(props(&v)["color"], "#aaaaaa");
        assert!(v.routes.is_empty());
    }
}
