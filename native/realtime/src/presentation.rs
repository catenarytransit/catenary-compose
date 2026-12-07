use serde_json::{json, Map, Value};

pub type Props = Map<String, Value>;
pub fn point(id: String, coords: [f64; 2], props: Props) -> Value {
    json!({"id":id,"coordinates":coords,"properties":props})
}
pub fn put(p: &mut Props, key: &str, v: impl Into<Value>) { p.insert(key.to_owned(), v.into()); }
pub fn copy(p: &mut Props, key: &str, v: &Value) {
    if !v.is_null() { p.insert(key.to_owned(), v.clone()); }
}

fn hex(rgb: [f64; 3]) -> String {
    let c = rgb.map(|n| n.round().clamp(0.,255.) as u8);
    format!("#{:02x}{:02x}{:02x}", c[0], c[1], c[2])
}
fn hsl(h: f64, s: f64, l: f64) -> String {
    let c = (1. - (2. * l - 1.).abs()) * s;
    let x = c * (1. - ((h / 60.) % 2. - 1.).abs());
    let m = l - c / 2.;
    let rgb = match h {
        h if h < 60. => [c,x,0.], h if h < 120. => [x,c,0.],
        h if h < 180. => [0.,c,x], h if h < 240. => [0.,x,c],
        h if h < 300. => [x,0.,c], _ => [c,0.,x],
    };
    hex(rgb.map(|n| (n + m)*255.))
}
// Mirrors ColorUtils.processColor, including its final dark-mode lightness rule.
pub fn colors(raw: &str) -> (String, String, String) {
    let s = raw.strip_prefix('#').unwrap_or(raw).trim();
    if s.len() != 6 || !s.bytes().all(|b| b.is_ascii_hexdigit()) {
        return (raw.into(), raw.into(), raw.into());
    }
    let n = u32::from_str_radix(s,16).expect("validated ASCII hex");
    let [r,g,b] = [((n>>16)&255) as f64, ((n>>8)&255) as f64, (n&255) as f64];
    let gamma = (0.299*r+0.587*g+0.114*b)/255.;
    let light = if gamma > 0.55 { hex([r,g,b].map(|v| v*0.55/gamma)) } else { raw.to_owned() };
    let [r,g,b] = [r/255.,g/255.,b/255.];
    let max = r.max(g).max(b); let min = r.min(g).min(b);
    let delta = max-min; let l = (max+min)/2.;
    let s = if delta == 0. { 0. } else { delta/(1.-(2.*l-1.).abs()) };
    let h = if delta == 0. { 0. } else if max == r { (g-b)/delta }
        else if max == g { (b-r)/delta+2. } else { (r-g)/delta+4. };
    let h = (h*60.).rem_euclid(360.);
    let new_l = if l < 0.6 { ((l*100.*25.).sqrt()+40.).min(100.)/100. } else { l };
    (hsl(h,s,new_l), hsl(h,s,(new_l+l)/2.), light)
}
pub fn occupancy(n: Option<i64>) -> &'static str {
    match n { Some(0)=>"∅",Some(1)=>"▢",Some(2)=>"▣",Some(3)=>"╬",
        Some(4)=>"╬☹╬",Some(5)=>"■",Some(6|8)=>"✗",_=>"" }
}
pub fn route_labels(chateau: &str, id: Option<&str>, short: Option<&str>, long: Option<&str>, head: Option<&str>) -> (String,String) {
    let raw = short.filter(|s| !s.is_empty()).or(long).unwrap_or("");
    let tag = match raw {
        "Metro E Line"=>"E","Metro A Line"=>"A","Metro B Line"=>"B","Metro C Line"=>"C",
        "Metro D Line"=>"D","Metro L Line"=>"L","Metro K Line"=>"K",
        "Metrolink Ventura County Line"=>"Ventura","Metrolink Antelope Valley Line"=>"Antelope",
        "Metrolink San Bernardino Line"=>"SB","Metrolink Riverside Line"=>"Riverside",
        "Metrolink Orange County Line"=>"Orange","Metrolink 91/Perris Valley Line"=>"91/Perris",
        "Metrolink Inland Empire-Orange County Line"=>"IE-OC",_=>raw,
    };
    let mut head = head.unwrap_or("").to_owned();
    if head == head.to_uppercase() {
        let lower = head.to_lowercase();
        let mut chars = lower.chars();
        head = chars.next().map(|c| c.to_uppercase().collect::<String>()+chars.as_str()).unwrap_or_default();
    }
    if chateau == "new-south-wales" { head = head.replace(" Station",""); }
    if chateau == "metro~losangeles" && head.contains("Line  - ") {
        head = head.split('-').nth(1).unwrap_or("").trim().to_owned();
    }
    if (tag == "J" || tag == "Z") && head.contains("Broad St") { head = "Broad St".into(); }
    let tag = if chateau=="mtr" && tag=="Disneyland Resort" { "DRL" }
        else if chateau=="nyct" && id.is_some_and(|s| s.contains("GS")) { "S" } else { tag };
    let abbreviate = |s: &str| s.replace("Counterclockwise","ACW").replace("Clockwise","CW");
    (abbreviate(&tag.replace(" Branch","").replace(" Line","")), abbreviate(&head))
}
pub fn java_id(chateau: &str, rtid: &str) -> String {
    format!("{chateau}:{rtid}").encode_utf16()
        .fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(i32::from(c))).wrapping_abs().to_string()
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn styling_parity() {
        assert_eq!(colors("#000000"),("#666666".into(),"#333333".into(),"#000000".into()));
        assert_eq!(colors("#ffffff").2,"#8c8c8c");
        assert_eq!(route_labels("nyct",Some("GS"),Some("Shuttle"),None,Some("BROAD ST")).0,"S");
        assert_eq!(java_id("a","b"),"95113");
    }
}
