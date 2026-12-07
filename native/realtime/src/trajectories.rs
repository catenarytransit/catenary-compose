use std::collections::{BTreeMap,BTreeSet};
use chrono::DateTime;
use serde::Deserialize;
use serde_json::{json,Value};
use crate::presentation::{self as ui,Props};

const GRACE:i64=30_000;
const PENDING_TTL:i64=60_000;
const WATERMARK_TTL:i64=300_000;
const MAX_CHUNKS:usize=4096;
const CATEGORIES:[&str;4]=["bus","metro","rail","other"];

#[derive(Deserialize)]
struct Subscription {bbox:[f64;4],modes:BTreeSet<String>}
struct Path {points:Vec<[f64;2]>,lengths:Vec<f64>,bbox:[f64;4]}
impl Path {
    fn new(points:Vec<[f64;2]>)->Option<Self> {
        let first=*points.first()?;
        let mut bbox=[first[0],first[1],first[0],first[1]];
        let mut lengths=vec![0.];
        for p in &points {
            if !p[0].is_finite() || !p[1].is_finite() || p[0].abs()>180. || p[1].abs()>90. {return None}
            bbox[0]=bbox[0].min(p[0]);bbox[1]=bbox[1].min(p[1]);
            bbox[2]=bbox[2].max(p[0]);bbox[3]=bbox[3].max(p[1]);
        }
        for pair in points.windows(2) {
            lengths.push(lengths.last().copied().unwrap_or(0.)+
                (pair[1][0]-pair[0][0]).hypot(pair[1][1]-pair[0][1]));
        }
        Some(Self{points,lengths,bbox})
    }
    fn at(&self,progress:f64)->[f64;2] {
        let length=*self.lengths.last().expect("nonempty path");
        if length==0. || progress<=0. {return self.points[0]}
        if progress>=1. {return *self.points.last().unwrap()}
        let target=length*progress;
        let end=self.lengths.partition_point(|&v|v<target).clamp(1,self.lengths.len()-1);
        let start=end-1;
        let span=self.lengths[end]-self.lengths[start];
        let t=if span>0. {(target-self.lengths[start])/span}else{0.};
        let a=self.points[start];let b=self.points[end];
        [a[0]+(b[0]-a[0])*t,a[1]+(b[1]-a[1])*t]
    }
}
struct Trajectory {id:String,mode:Option<String>,dep:i64,arr:i64,category:&'static str,path:Path,props:Props}
impl Trajectory {
    fn new(w:&Value,now:i64)->Option<Self> {
        let t=&w["content"];
        let id=t["unique_trip_id"].as_str().or(t["trip_id"].as_str())?.to_owned();
        let stops=t["stops"].as_array()?;
        let time=|v:&Value| DateTime::parse_from_rfc3339(v.as_str()?).ok().map(|t|t.timestamp_millis());
        let dep=time(&stops.first()?["departure"])?;
        let arr=time(&stops.last()?["arrival"])?;
        if arr<dep || now>arr.saturating_add(GRACE) {return None}
        let mut points=Vec::new();
        for segment in t["segments"].as_array()? {
            if let Some(coords)=segment["coordinates"].as_array() {
                for p in coords {points.push([p.get(0)?.as_f64()?,p.get(1)?.as_f64()?]);}
            }
        }
        let path=Path::new(points)?;
        let mode=t["mode"].as_str().map(str::to_owned);
        let route_type=t["route_type"].as_i64().unwrap_or_else(||match mode.as_deref() {
            Some("tram"|"cable_car"|"funicular")=>0,Some("subway"|"metro")=>1,Some("rail")=>2,
            Some("ferry")=>4,Some("gondola"|"aerial_tramway"|"aerial_tram"|"aerial_lift"|"aerialway"|"gondola_lift")=>6,_=>3
        });
        let category=match route_type {3|11=>"bus",0|1|5|7=>"metro",2=>"rail",_=>"other"};
        let display=t["route_short_name"].as_str().or(t["display_name"].as_str()).unwrap_or("");
        let short=t["trip_short_name"].as_str().unwrap_or(display);
        let raw=t["color"].as_str().unwrap_or("#aaaaaa");
        let (dark,bearing,light)=ui::colors(raw);
        let mut props:Props=serde_json::from_value(json!({
            "speed":"","color":raw,"chateau":t["chateau_id"].as_str().unwrap_or(""),
            "route_type":route_type,"tripIdLabel":short,"maptag":display,"trip_short_name":short,
            "route_short_name":t["route_short_name"].as_str().unwrap_or(display),
            "route_long_name":t["route_long_name"].as_str().unwrap_or(""),
            "contrastdarkmode":dark,"contrastdarkmodebearing":bearing,"contrastlightmode":light,
            "routeId":t["route_id"].as_str().unwrap_or(""),
            "headsign":stops.last()?["name"].as_str().unwrap_or(""),
            "text_color":t["text_color"].as_str().unwrap_or("#ffffff"),
            "crowd_symbol":"","occupancy_status":"","delay_label":"","delay":0,"stop_route_type":route_type
        })).ok()?;
        for key in ["trip_id","start_time","start_date"] {
            if t[key].as_str().is_some_and(|s|!s.trim().is_empty()) {ui::copy(&mut props,key,&t[key]);}
        }
        Some(Self{id,mode,dep,arr,category,path,props})
    }
    fn allowed(&self,s:&Subscription)->bool {
        if s.modes.is_empty() {return false}
        if self.mode.as_ref().is_some_and(|mode|!s.modes.contains(mode)) {return false}
        let a=self.path.bbox;let b=s.bbox;
        // Conservative longitude overlap for dateline-spanning viewports/paths.
        a[1]<=b[3] && a[3]>=b[1] &&
            (b[0]>b[2] || a[2]-a[0]>180. || (a[0]<=b[2] && a[2]>=b[0]))
    }
}
struct Snapshot {stamp:i64,received:i64,trips:BTreeMap<String,Trajectory>}
struct Pending {stamp:i64,received:i64,total:usize,chunks:BTreeMap<usize,Vec<Trajectory>>}
#[derive(Default)]
pub struct Trajectories {
    subscription:Option<Subscription>,
    active:BTreeMap<String,Snapshot>,
    pending:BTreeMap<String,Pending>,
}
impl Trajectories {
    pub fn subscribe(&mut self,value:Value)->Result<(),String> {
        let sub:Subscription=serde_json::from_value(value).map_err(|e|e.to_string())?;
        for snapshot in self.active.values_mut() {snapshot.trips.retain(|_,t|t.allowed(&sub));}
        // Pending chunks are filtered again on completion against the latest viewport.
        self.subscription=Some(sub);
        Ok(())
    }
    fn gc(&mut self,now:i64) {
        self.pending.retain(|_,p| now.saturating_sub(p.received)<=PENDING_TTL);
        self.active.retain(|_,s| {
            s.trips.retain(|_,t|now<=t.arr.saturating_add(GRACE));
            !s.trips.is_empty() || now.saturating_sub(s.received)<=WATERMARK_TTL
        });
    }
    pub fn ingest(&mut self,msg:Value,now:i64) {
        self.gc(now);
        let Some(sub)=&self.subscription else{return};
        if msg["client_reference"].as_str().is_some_and(|s|s!="trajectories_layer") {return}
        let Some(chateau)=msg["chateau"].as_str() else{return};
        let Some(stamp)=msg["timestamp"].as_i64() else{return};
        let Some(total)=msg["total_chunks"].as_u64().and_then(|n|usize::try_from(n).ok()) else{return};
        let Some(index)=msg["chunk_index"].as_u64().and_then(|n|usize::try_from(n).ok()) else{return};
        if total>MAX_CHUNKS || (total==0 && index!=0) || (total>0 && index>=total) {return}
        if self.active.get(chateau).is_some_and(|s|stamp<=s.stamp) ||
            self.pending.get(chateau).is_some_and(|p|stamp<p.stamp) {return}
        if total==0 {
            self.pending.remove(chateau);
            self.active.insert(chateau.into(),Snapshot{stamp,received:now,trips:Default::default()});
            return
        }
        let Some(content)=msg["content"].as_array() else{return};
        let p=self.pending.entry(chateau.into()).or_insert_with(||Pending{stamp,received:now,total,chunks:Default::default()});
        if p.stamp!=stamp {*p=Pending{stamp,received:now,total,chunks:Default::default()};}
        if p.total!=total || p.chunks.contains_key(&index) {return}
        let trips=content.iter().filter_map(|w|Trajectory::new(w,now)).filter(|t|t.allowed(sub)).collect();
        p.chunks.insert(index,trips);
        if p.chunks.len()==p.total {
            let p=self.pending.remove(chateau).expect("complete pending snapshot");
            let trips=p.chunks.into_values().flatten().filter(|t|t.allowed(sub)).map(|t|(t.id.clone(),t)).collect();
            self.active.insert(chateau.into(),Snapshot{stamp,received:now,trips});
        }
    }
    pub fn render(&mut self,now:i64)->Value {
        self.gc(now);
        let mut result:BTreeMap<&str,Vec<Value>>=CATEGORIES.into_iter().map(|c|(c,Vec::new())).collect();
        for snapshot in self.active.values() {for t in snapshot.trips.values() {
            if now<t.dep.saturating_sub(GRACE) {continue}
            let progress=if t.arr==t.dep {if now>=t.arr {1.}else{0.}}else{
                ((now as f64-t.dep as f64)/(t.arr as f64-t.dep as f64)).clamp(0.,1.)
            };
            let mut props=t.props.clone();ui::put(&mut props,"timestamp",now);
            result.get_mut(t.category).unwrap().push(ui::point(format!("trajectory_{}",t.id),t.path.at(progress),props));
        }}
        json!(result)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn path_lengths_are_precomputed_and_zero_length_safe() {
        let p=Path::new(vec![[0.,0.],[0.,0.],[1.,0.],[1.,3.]]).unwrap();
        assert_eq!(p.at(0.5),[1.,1.]);
        assert_eq!(p.at(0.),[0.,0.]);
        assert_eq!(p.at(1.),[1.,3.]);
        assert_eq!(Path::new(vec![[2.,3.],[2.,3.]]).unwrap().at(0.5),[2.,3.]);
    }
    fn chunk(stamp:i64,index:usize,total:usize,id:&str)->Value {
        json!({"chateau":"a","timestamp":stamp,"chunk_index":index,"total_chunks":total,
            "content":[{"content":{"trip_id":id,"mode":"rail","stops":[{"departure":"1970-01-01T00:00:01Z"},{"arrival":"1970-01-01T00:01:01Z"}],
            "segments":[{"coordinates":[[0.,0.],[1.,0.]]}]}}]})
    }
    #[test]
    fn chunks_atomic_duplicate_safe_and_expiring() {
        let mut t=Trajectories::default();
        t.subscribe(json!({"bbox":[-10.,-10.,10.,10.],"modes":["rail"]})).unwrap();
        t.ingest(chunk(1,1,2,"b"),1000);
        t.ingest(chunk(1,1,2,"b"),1000);
        assert_eq!(t.render(1000)["rail"],json!([]));
        t.ingest(chunk(1,0,2,"a"),1000);
        assert_eq!(t.render(31_000)["rail"].as_array().unwrap().len(),2);
        assert_eq!(t.render(31_000)["rail"][0]["coordinates"],json!([0.5,0.]));
        t.ingest(chunk(2,1,2,"b"),31_000);
        assert_eq!(t.render(31_000)["rail"].as_array().unwrap().len(),2);
        t.ingest(chunk(3,0,0,""),31_000);
        assert_eq!(t.render(31_000)["rail"],json!([]));
        t.ingest(chunk(2,0,2,"a"),31_000);
        assert_eq!(t.render(31_000)["rail"],json!([]));
        t.ingest(chunk(4,0,1,"a"),31_000);
        assert_eq!(t.render(92_000)["rail"],json!([]));
        assert!(t.active["a"].trips.is_empty());
        t.ingest(chunk(5,0,2,"a"),100_000);
        t.render(161_000);
        assert!(t.pending.is_empty());
    }
}
