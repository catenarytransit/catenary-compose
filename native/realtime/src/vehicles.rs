use std::collections::{BTreeMap, BTreeSet};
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
    list_of_agency_ids: Option<Vec<String>>,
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
struct Group { stamp:u64, zoom:u8, agencies:BTreeSet<String>, tiles:Tiles }
#[derive(Default)]
pub struct Vehicles {
    groups:BTreeMap<(String,String),Group>,
    subscription:Option<Subscription>,
}
impl Vehicles {
    pub fn subscribe(&mut self,data:Value)->Result<(),String> {
        let sub:Subscription=serde_json::from_value(data).map_err(|e|e.to_string())?;
        self.groups.retain(|(cat,_),g| {
            g.tiles.retain(|&(x,y),_| sub.allows(cat,g.zoom,x,y));
            !g.tiles.is_empty()
        });
        self.subscription=Some(sub);
        Ok(())
    }
    pub fn ingest(&mut self,chateaus:Value)->bool {
        let Some(chateaus)=chateaus.as_object() else {return false};
        let Some(sub)=&self.subscription else {return false};
        let mut changed=false;
        for (chateau,value) in chateaus {
            let Some(categories)=value["categories"].as_object() else {continue};
            for (cat,value) in categories {
                if !CATEGORIES.contains(&cat.as_str()) || !sub.categories.contains(cat) || value.is_null() {continue}
                let Ok(payload)=serde_json::from_value::<Payload>(value.clone()) else {continue};
                let key=(cat.clone(),chateau.clone());
                let g=self.groups.entry(key.clone()).or_insert_with(||Group{
                    stamp:0,zoom:payload.z_level,agencies:Default::default(),tiles:Default::default()
                });
                if payload.last_updated_time_ms<g.stamp {continue}
                if payload.replaces_all || g.zoom!=payload.z_level {g.tiles.clear();}
                g.stamp=payload.last_updated_time_ms;
                g.zoom=payload.z_level;
                if let Some(agencies)=payload.list_of_agency_ids {g.agencies=agencies.into_iter().collect();}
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

    fn dedup(g:&Group)->BTreeMap<&str,&Vehicle> {
        let mut unique=BTreeMap::<&str,&Vehicle>::new();
        for tile in g.tiles.values() {for (id,v) in tile {
            if unique.get(id.as_str()).is_none_or(|old| v.timestamp>=old.timestamp) {
                unique.insert(id,v);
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

    pub fn route_demands(&self,cache:&Value)->Value {
        let mut visible=BTreeSet::new();
        let mut requests=BTreeMap::<&str,BTreeSet<&str>>::new();
        for ((_,chateau),g) in &self.groups {
            visible.insert(chateau.as_str());
            if Self::dedup(g).values().any(|v| v.route().is_some_and(|id|cache[chateau.as_str()][id].is_null())) {
                requests.entry(chateau).or_default().extend(g.agencies.iter().map(String::as_str));
            }
        }
        json!({"visible":visible,"requests":requests})
    }
    pub fn render(&self,options:&Value)->Value {
        let mut result:BTreeMap<&str,Vec<Value>>=CATEGORIES.into_iter().map(|c|(c,Vec::new())).collect();
        let cache=&options["routes"];
        let dark=options["dark"].as_bool().unwrap_or(false);
        let us=options["usUnits"].as_bool().unwrap_or(false);
        let decimal=options["decimal"].as_str().unwrap_or(".");
        let zero=options["zero"].as_str().and_then(|s|s.chars().next()).unwrap_or('0');
        let mut color_cache=BTreeMap::new();
        for ((cat,chateau),g) in &self.groups {
            let out=result.get_mut(cat.as_str()).expect("known category");
            for (id,v) in Self::dedup(g) {
                let Some(pos)=&v.position else {continue};
                if !pos.longitude.is_finite() || !pos.latitude.is_finite() ||
                    pos.longitude.abs()>180. || pos.latitude.abs()>90. {continue}
                let trip=v.trip.as_ref().unwrap_or(&Value::Null);
                let vehicle=v.vehicle.as_ref().unwrap_or(&Value::Null);
                let label=vehicle["label"].as_str().filter(|s|!s.trim().is_empty()).or(vehicle["id"].as_str()).unwrap_or("");
                let label=if chateau=="new-south-wales" && label.contains(" to ") {vehicle["id"].as_str().unwrap_or("")} else {label};
                let route=v.route().map(|id| &cache[chateau.as_str()][id]).unwrap_or(&Value::Null);
                let color=route["color"].as_str().unwrap_or("#aaaaaa");
                let text_color=route["text_color"].as_str().unwrap_or("#000000");
                let colors=color_cache.entry(color).or_insert_with(||ui::colors(color));
                let (tag,headsign)=ui::route_labels(chateau,v.route(),route["short_name"].as_str(),route["long_name"].as_str(),trip["trip_headsign"].as_str());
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
                ui::copy(&mut p,"route_short_name",&route["short_name"]);
                ui::copy(&mut p,"route_long_name",&route["long_name"]);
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
        assert_eq!(v.route_demands(&json!({}))["requests"]["a"],json!(["agency"]));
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
