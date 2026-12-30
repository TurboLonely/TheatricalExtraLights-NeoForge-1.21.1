# Changelog

## 1.4.12.2 (NeoForge 1.21.1)

### Sodium 0.8 + Iris 1.8 + Complementary Shaders Compatibility
- **Full raymarched volumetric beams & GPU gobo projection under Iris / Complementary Shaders**: queued `GoboGPUProjector` and `RaymarchBeamRenderer` jobs when an Iris shaderpack is active and composited them at `RenderLevelStageEvent.Stage.AFTER_LEVEL` (right after Iris's `finalizeLevelRendering()` pass) using Iris's exact `depthtex0` depth buffer and camera/projection matrices.
- **Format-matched OpenGL depth blitting (`SceneDepthCopy`)**: replaced `TextureTarget` + per-frame reflection with a dedicated depth-only FBO + 2D depth texture matching the exact GL internal format of `mainRenderTarget.getDepthTextureId()` (`GL_DEPTH_COMPONENT24`, `GL_DEPTH24_STENCIL8`, `GL_DEPTH32F_STENCIL8`, `GL_DEPTH_COMPONENT32F`), eliminating `GL_INVALID_OPERATION` depth blits under NeoForge stencil targets and Iris/Complementary shaders.
- **Iris shadow-pass skipping & shaderpack-safe beam/fallback programs**: skipped beam/gobo/jet submission during `IrisCompat.isRenderingShadowPass()` while preserving opaque fixture shadow casting; switched `Beam2DRenderTypes.BEAM_SHADERS` and all 39 legacy `TheatricalRenderTypes` beam renderers to `RENDERTYPE_LIGHTNING_SHADER` (`gbuffers_lightning`) for smooth alpha gradients without flat shading or cave darkening; upgraded `LEGACY_SLICES` fallback RenderTypes from `RENDERTYPE_BEACON_BEAM_SHADER` (mismatched format + Complementary Bayer64 dither) to `RENDERTYPE_EYES_SHADER` (`NEW_ENTITY` emissive); fixed 98 renderers capturing outer `multiBufferSource` inside `LazyRenderer` instead of `bufferSource`; added missing `LIGHTMAP` shard to `LensRenderTypes.LENS`/`FLAME`; made `BeamSpotLighting` use `ThreadLocal<Memo>` for contention-free Sodium parallel chunk meshing.
- **Shader & shadow accuracy fixes**: fixed >64 m / >96 m unoccluded shadow clipping in `beam_raymarch.fsh` and `gobo_projector.fsh`, moved `dFdx`/`dFdy` before conditional `discard` in `gobo_projector.fsh`, fixed `"srcrgb": "srcalpha"` in `gobo_projector.json`, fixed `GoboGPUProjector` & `LaserRenderer` mount-transform alignment, and throttled moving-head 64×64 shadow-map rebuilds in `BeamShadowOccluders` to 10 Hz (`MIN_MOVING_REBUILD_TICKS = 2`) for 6×–12× lower CPU raycast load during fast sweeps.

### Crashes, Memory, Security, Followspot & Gameplay Fixes
- **Eliminated 2.1 MB/fixture heap overhead (`VolumetricBeamRenderer`)**: lazily allocated stacked slice vertex/center buffers only when `LEGACY_SLICES` actually runs (0 bytes allocated in default Raymarch mode, saving 200 MB – 1 GB+ heap on large stages).
- **Restored NeoForge Followspot operator camera & fixed disconnect crash loop**: implemented `FollowspotCameraNeoForge` (`ViewportEvent.ComputeCameraAngles`), cleared active session before sending exit packets with connection null-guards in `FollowspotFixtureCameraSession`, and preserved extended channels (gobo/prism/shutters) when piloting Extra Lights heads from `FollowspotConsoleBlockEntity`.
- **Mixin, Codec, Config & Dedicated-Server safety**: replaced premature `Class.forName` loading in `ExtraLightsMixinPlugin` with `ClassLoader.getResource`, fixed case-insensitive `JetVariant.CODEC` (`JETCone`/`JETBloom`/`JETFog`/`JETFan`), added explicit `MapCodec` to `FireworkLauncherBlock`, guarded `TheatricalExtraLightsConfig` against malformed JSON and null boxed fields, isolated client-only `Minecraft` references out of `InvisiblelightBlock` and `FireworkRenderDistances`, and guarded `dmxValues` bounds across 100+ block entities.
- **Comprehensive C2S/S2C packet security**: added `PacketSecurity` enforcing `ServerPlayer`, 64-block range, `level.isLoaded(pos)` (preventing unloaded-chunk sync-load DoS), Overworld DMX network membership/public/op checks, bounded byte-array reads (`SetLedFacadePixelsPacket`, `LedFacadeFramesPacket`), `Float.isFinite` clamping across all 13 C2S packets, and fixed sparse-chunk upload memory DoS + request rate-limiting in `ModNetworking`.
- **Pyro, Firework, Strobe, LED Facade, GUI & Survival drops**: registered `FireworkLauncherRenderer` (with per-preset model caching) for all 73 firework launchers and synced `RgbFireworkLauncherBlockEntity` `EffectDmx`; fixed directional particle velocities (`count = 0`) and idle DMX sync spam on `FlameProjectorBlockEntity` and `GerbBlockEntity`; fixed `FireworkRocketTracker` oldest-first eviction, `FireworkRocketEntity` server fade descent, and `FireworkSmokeEffects` config check; cut `LaserBlockEntity` dynamic light/raytrace during emergency stop; eliminated idle `byte[512]` allocations in `LedFacadeBlockEntity`; preserved saved state in `StrobeBlockEntity.loadAdditional`; made `beamOpacity` update live across 43 renderers; cleaned all client caches/textures/sounds on disconnect; fixed `ExtraLightsConfigScreen` Profile card layout rebuild & 1-based address clamping; generated Survival self-drop loot tables and `minecraft:mineable/pickaxe` tag for all 202 blocks.

## 1.4.12.1 (NeoForge 1.21.1)

### Rendering, Shaders & Shadows (Fixes all 3 known LED Fountain issues)
- **Replaced coarse voxel shadow grid with a 64×64 light-space exact block-depth shadow map** (`BeamShadowOccluders`, `beam_raymarch.fsh`, `gobo_projector.fsh`): uses chunk-cached 3D voxel DDA and 4-tap PCF sampling with block occlusion evaluated before entity AABBs, preventing wall-leaking shadows and double shadows, while interpolating entity boxes with `partialTick`.
- **Fixed fullscreen top-of-screen rendering artifacts and cone alignment**: fixed MC 1.21.1 `RenderLevelStageEvent` camera/modelview matrix handling in `RaymarchBeamRenderer` and `GoboGPUProjector`, captured post-translucent scene depth cleanly via `SceneDepthCopy` (Fabulous-graphics safe, no OpenGL read-while-bound UB), stabilized wide-cone ray-cone intersection math (`Citardauq` formula), eliminated double close-up LOD cuts and hard noise seams, and unified `LEDfountainRenderer` + all 10 `par56_*Renderer` lens poses and `widthScale`/`heightScale`.
- **Fixed all missing purple/black textures and blockstates**: added missing `"particle"` textures to 12 models (including LED Fountain), replaced all `"#missing"` face textures across 11 block models, fixed `led_panels.json` broken model path, and created 8 missing blockstate JSONs.

### Dedicated Server Safety, Security & Bug Fixes
- **Dedicated-server networking & interaction safety**: registered S2C payload types (`SYNC_MAPPINGS`, `SEND_GOBO`) on dedicated servers in `ModNetworking`; moved client-only `TheatricalClient.DEBUG_BLOCKS` handling strictly client-side across 77 fixture blocks and fixed missing crouch checks on 23 more; removed client-only `Minecraft.getInstance()` calls from 4 water-jet block entities.
- **Gobo upload security**: added strict path-traversal sanitization in `GoboFileManager` and `CustomGoboLoader`, plus chunk count / byte size / per-player buffer caps and disconnect cleanup in `ModNetworking`.
- **GUI & fixture fixes**: fixed MC 1.21.1 double-blur crash (`Can only blur once per frame`) in `ExtraLightsSettingsScreen` when opened from the Mods list, registered `ModKeybinds.CONFIG_MENU` properly on NeoForge `RegisterKeyMappingsEvent`, fixed double `FixtureMountTransform` on `Iris700GoboRenderer`, fixed 9 broken `getTranslationKey()` entries, migrated `Flow2JetBlock.getCloneItemStack` to `DataComponents.BLOCK_STATE`, and fixed `LedFacadeRenderer` high-smoothing cropping bug.

### Performance
- **Eliminated Sodium chunk-rebuild thrash**: fixed `StrobeRenderHelper.markSectionDirty` block-vs-section coordinate bug and removed redundant 20 Hz section dirtying in `ExtraLightsLightBlockEntity`.
- **Render & entity culling**: allowed Sodium / EntityCulling to cull unlit fixtures via `shouldRenderOffScreen`, removed 2 copy-pasted duplicate beam loops and log spam in `LaserRenderer` with 20 Hz raycast caching, capped `WaterJetClientEffects` particle/spin updates to 60 Hz for high-FPS clients, cached reflection handles in `TheatricalDmxFrameBridge` & `TheatricalNetworkAccess`, eliminated per-frame GC churn in `LedFacadeRenderer`, and prevented idle DMX sync spam in `WaterJetBloom/Cone/FogBlockEntity`.

## 1.4.12 (mc 1.20.1)

### Gobo moving heads
- Profile personality is now **29ch - Profile 16bit**: two new channels after the prism rotation for an **animation wheel** (11: out / flames / water / clouds / breakup, 12: indexed orientation or continuous scroll in both directions). The effect texture scrolls in front of the gate and modulates both the volumetric beam and the projected gobo. Channels 13-29 shift by two (frost, zoom, focus, pan/tilt 16 bit, speed, framing shutters).

### Rendering
- **Shadows in the beam and on the projected spot.** Blocks and entities that cross the cone now cut the light behind them: an occupancy grid of the blocks around each beam (rebuilt every half second or when the beam leaves it) plus up to 8 entity boxes are tested in both the volumetric and the gobo projector shaders. Config `beamShadows` (default on).
- Raymarch **sample LOD** when the camera is inside or next to a cone: fewer steps per ray (and cheaper haze) so close-up beams no longer stall the GPU, including on Low. Energy is kept by scaling with step size. Distant beams still drop samples as before.

### Fixes
- The **O** key (Open Configuration Menu) now opens the real settings screen instead of the empty legacy one.
- Custom gobos larger than one network chunk are reassembled before decoding, so players fetching them from the server get the image.
- Profile card waiting text no longer says "28ch".

### Docs
- New VitePress wiki under `docs/` (guides, full fixture reference, grandMA2 files); grandMA2 generator and XML files added under `tools/grandma2/`.

## 1.4.11 (mc 1.20.1)

- Fixed a client crash with Shimmer when a Profile head had its shutter closed (dynamic light registered without an emission position).
- Beam haze is now anchored in world space: moving a head sweeps the beam through the haze instead of dragging the haze along.
### Gobo moving heads
- New **27ch - Profile 16bit** personality on the 8 gobo heads: shutter (0 closed, 1-254 strobe 0.5 to 10 Hz in whole ticks, 255 open), 16-bit dimmer, RGB, gobo wheel and rotation, 3-, 6- or 9-facet prism with indexed or continuous rotation, shown in the gobo preview, frost, zoom, focus, 16-bit pan/tilt, pan/tilt speed, framing shutters.
- Heads now travel to their target with a motor model (720 to 25 deg/s with easing) instead of jumping; the speed channel sets the pace, 0 = tracking.
- Prism splits the volumetric beam and the projected gobo into three facets; frost softens the projected spot.

### Followspot console
- 8 position presets (pan, tilt, intensity, focus): keys 1-8 recall, Shift+1-8 store in control mode; click / Shift+click in the console screen; preset strip in the HUD.

### Cleanup
- Removed the laser block entity debug logging.
- Fixed the one-frame beam flicker on every DMX change (block entity data is now sent without a chunk rebuild).

## 1.4.10 (mc 1.20.1)

- 19ch framing-shutter personality (A/B blades, frame rotation) on gobo heads, clipping the raymarch beam and the projected spot.
- Redesigned config screens (TelUi), custom gobo screen, GUI-scale fit; DMX-driven heads no longer show pan/tilt faders.
- Laser screen with emergency stop; pyro screen with arm/disarm key; every block moved off the generic DMX screen.
- Gobo & framing-shutter live preview in the gobo head screen.
- Followspot console rework: mouse aiming, operator HUD, screen-space aim mapping, camera aligned with Theatrical's real light direction on hung fixtures.
- Iris/Oculus probe cached instead of reflecting every frame.
- Fixed z-fighting on the gobo spot, StackOverflowError when opening the config screen.
