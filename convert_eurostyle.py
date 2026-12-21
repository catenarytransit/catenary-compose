import json
import re
from pathlib import Path

geojson = json.loads(
    Path("eurostyle.geojson").read_text(encoding="utf-8")
)

path = Path(
    "app/src/main/java/com/catenarymaps/catenary/EurostyleZone.kt"
)

source = path.read_text(encoding="utf-8")

for i, feature in enumerate(geojson["features"], start=1):
    ring = feature["geometry"]["coordinates"][0]

    points = ",\n".join(
        f"        LatLng({lat}, {lon})"
        for lon, lat in ring
    )

    replacement = (
        f"    private val P{i} = listOf(\n"
        f"{points}\n"
        f"    )"
    )

    source, count = re.subn(
        rf"    private val P{i} = listOf\([\s\S]*?\n    \)",
        replacement,
        source,
        count=1
    )

    assert count == 1, f"Polygon P{i} not found"

path.write_text(source, encoding="utf-8")