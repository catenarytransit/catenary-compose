# MapLibre Compose 0.22 migration

MapLibre Compose 0.15 switched Android to its Native FFI integration; 0.22
uses the packaged FFI runtime 0.202612.5. Do not add
`org.maplibre.gl:android-sdk:13.8.1` alongside it: that would package an
unused second rendering engine. The Native Android version does not control
the FFI engine revision. The Compose Android POM declares Kotlin 2.5.0, and the
upstream Android setup requires compile SDK 37.2.

The Catenary adapters preserve the existing map content and camera interfaces
while the native engine is migrated. Sources retain application data rather
than a handle belonging to a particular loaded style. Map clicks query
features asynchronously; each new click cancels the previous selection query.
Camera padding is represented as viewport insets.

## Validation before merging

- CI: resolve dependencies; compile debug/release Kotlin; run unit tests and
  assemble debug. The APK must include the FFI and Catenary Rust libraries for
  every supported ABI, without the legacy MapLibre SDK.
- On Vulkan and OpenGL ES devices, verify style switching, background/resume,
  rotation, every transit layer and label, realtime positions and trajectories,
  and flood/wildfire layers.
- Check tap selection precedence (OSM stations, vehicles, stops, routes and POIs),
  GPS follow/recenter, draggable pin, route/transfer bounds fitting, and bottom
  sheet camera padding in portrait and landscape.
- Compare native memory and map load/pan latency against main. Check that style
  reloads and rapid realtime source changes preserve the newest data.

This change is a migration candidate; it has not been device-tested.
