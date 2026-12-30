# Theatrical: Extra Lights — NeoForge 1.21.1 (Unofficial Port)

> **This is an unofficial, community-made port.** It is **not** affiliated with, endorsed by, or
> supported by the original authors. All credit for the mod itself goes to the original
> Extra Lights team — see [Credits & Attribution](#credits--attribution).
>
> **这是一个非官方移植版**，与原作者团队无隶属关系，也未获得其背书或支持。模组本体的全部
> 功劳归原作者团队所有，详见下方的署名与致谢章节。

A port of [Theatrical: Extra Lights](https://github.com/dumann089/TheatricalExtraLights) to
**Minecraft 1.21.1 / NeoForge**, built on [Architectury](https://github.com/architectury).

Extra Lights is an addon for [Theatrical](https://github.com/theatricalmod/Theatrical) that adds
extra live-event fixtures — moving heads, LED panels, PARs, lasers, water jets, pyro, and more —
controlled over DMX / Art-Net just like the base mod.

> **This is an addon.** [Theatrical](https://github.com/theatricalmod/Theatrical) is **required**.
> Keep both mods on compatible versions.

---

## About this port

This repository is **NeoForge-only**. The upstream multi-loader layout was reduced so that only the
NeoForge target is built:

| | Upstream | This port |
|---|---|---|
| Loaders | Fabric + Forge | **NeoForge only** |
| Minecraft | 1.20.1 | **1.21.1** |
| Modules | `common`, `fabric`, `forge` | `common`, `neoforge` |

Work done in this port, on top of the upstream sources:

- Removed the `fabric` and `forge` modules and reworked `settings.gradle` / `build.gradle` so only
  `common` + `neoforge` are built.
- Completed the Minecraft 1.20.1 → 1.21.1 API migration (rendering / vertex API, data components,
  `RegistryFriendlyByteBuf`-based networking, screen input handling, and more).
- Reworked the networking layer for the NeoForge payload system (including dedicated-server S2C
  payload registration and gobo upload sanitization / bounds validation).
- Rebuilt volumetric beam & gobo depth-shadow rendering for NeoForge 1.21.1 with full **Sodium 0.8 +
  Iris 1.8 + Complementary Shaders** compatibility: renders full raymarched volumetric beams, GPU
  gobo projections, and 64×64 light-space exact depth shadows post-final via `AFTER_LEVEL` against
  Iris's `depthtex0` with format-matched depth blitting, skips Iris shadow passes for beams, and
  routes 2D/4D beams and legacy slice fallbacks through shaderpack-safe emissive programs.
- Restored NeoForge `FollowspotCameraNeoForge` operator aiming, registered tilting mortar renderers
  for all 73 firework launchers, added Survival self-drop loot tables and `mineable/pickaxe` tags
  for all 202 blocks, hardened all C2S/S2C network packets, and eliminated `VolumetricBeamRenderer`
  2.1 MB/fixture heap overhead.
- Fixed dedicated-server crashes across 100+ fixture blocks and water-jet block entities, eliminated
  Sodium chunk-rebuild thrashing, and optimized laser, water-jet, LED facade, and DMX bridge
  performance.
- Removed the optional Shimmer compatibility layer — the `ReloadShaderManager` mixin and its shader
  resource providers were specific to the 1.20.1 rendering stack and no longer apply on 1.21.1.

Upstream features, content, textures and assets are unchanged, except for the addition of a
built-in Simplified Chinese language file (`assets/theatricalextralights/lang/zh_cn.json`) and fixes
for missing particle/model/blockstate assets.

---

## Known issues & notes

All three previously documented LED Fountain issues from `1.4.12` (wall-leaking / double entity
shadows, fullscreen top-of-screen rendering artifacts, and missing purple/black particle/model
textures) have been **fixed in `1.4.12.1`**.

Remaining technical notes:

- **Entity shadows per beam:** Dynamic entity shadow casting tracks up to 8 entities per active beam
  (blocks are occluded with an exact 64×64 light-space depth shadow map).
- **Sodium + Iris + Complementary Shaders:** Supported natively as of `1.4.12.2`! Raymarched
  volumetric beams, GPU gobo projections, and 64×64 depth shadows composite post-final (`AFTER_LEVEL`)
  against Iris's exact `depthtex0` depth buffer, while opaque fixture bodies cast shadows and beams
  skip Iris's shadow pass.

If you encounter any new bugs in this port, please open an issue in this repository.

---

## Requirements

| | Version |
|---|---|
| Minecraft | 1.21.1 |
| Mod loader | NeoForge 21.1.x (built against 21.1.251) |
| Architectury API | 13.x |
| Theatrical | 1.0.0-alpha.23 or newer (use the companion NeoForge port) |
| Java | 21 |

**Required dependencies** (neither is bundled): [Architectury API](https://www.curseforge.com/minecraft/mc-mods/architectury-api)
(NeoForge, 13.x) and [Theatrical](https://github.com/theatricalmod/Theatrical). The addon will not
load without them.

## Installation

1. Install Minecraft 1.21.1 with **NeoForge**.
2. Drop [Architectury API](https://www.curseforge.com/minecraft/mc-mods/architectury-api) (NeoForge 13.x), **Theatrical**, and this addon into your `mods` folder.
3. Launch the game.

## Downloads

Grab the latest jar from the [**Releases**](../../releases) page of this repository:

- `TheatricalExtraLights-neoforge-<version>-mc1.21.1.jar` — the addon itself.

This port ships a **built-in Simplified Chinese localization**
(`assets/theatricalextralights/lang/zh_cn.json` inside the jar). Set the game language to
*简体中文 (Simplified Chinese)* and it applies automatically — **no separate resource pack is
required**.

## Building from source

```bash
# JDK 21 required
./gradlew :neoforge:build
```

The addon compiles against the companion Theatrical NeoForge port, expected as a sibling checkout
(`../theatrical-1.21.1`) with its dev jars built (`:neoforge:build`, `:common:build`).

The mod jar is produced in `neoforge/build/libs/`. Use the plain
`TheatricalExtraLights-neoforge-<version>-mc1.21.1.jar` (not `-dev-shadow` or `-sources`) for
installation.

To run a development client:

```bash
./gradlew :neoforge:runClient
```

---

## Credits & Attribution

**Original addon — all credit belongs to the Extra Lights team:**

- Repository: [dumann089/TheatricalExtraLights](https://github.com/dumann089/TheatricalExtraLights)
- Documentation / wiki: [Theatrical: Extra Lights wiki](https://extra-light.nailec.fr/)
- Base mod: [theatricalmod/Theatrical](https://github.com/theatricalmod/Theatrical)
- Discord: [Join the Discord](https://discord.gg/7qMs5d6)

Authors:

- dumann089
- Rushmead
- J8-Diablo
- nailec

This port is maintained by [TurboLonely](https://github.com/TurboLonely). Please **do not** report
bugs in this port to the original authors — open an issue in this repository instead. For the
original addon on supported versions, use the upstream pages above.

## License

Licensed under the **MIT License**, the same license as the upstream project.

```
MIT License

Copyright (c) 2025 Stuart Pomeroy
```

See [LICENSE](LICENSE) for the full text. The original copyright notice and permission notice are
retained, as required by the license. If you redistribute this or a modified version, keep the
`LICENSE` file and this attribution intact.

---

## 中文说明

**这是一个非官方移植版**，将 [Theatrical: Extra Lights](https://github.com/dumann089/TheatricalExtraLights)
移植到 **Minecraft 1.21.1 + NeoForge**。模组本体由原作者团队开发，版权归其所有（MIT 协议），
本仓库仅为 NeoForge 1.21.1 的适配版本，与原作者团队无关。

**这是 Theatrical 的附属模组**，必须同时安装 [Theatrical](https://github.com/theatricalmod/Theatrical)
才能使用。

**环境要求：** Minecraft 1.21.1、NeoForge 21.1.x、Architectury API 13.x、Theatrical
1.0.0-alpha.23 或更高版本、Java 21。

**安装：** 安装 NeoForge 后，把 Architectury API、Theatrical 与本附属模组的 jar 一起放进
`mods` 文件夹即可。

**本移植版改动：** 移除 Fabric / Forge 模块（仅保留 NeoForge）、移除可选的 Shimmer 兼容层
（`ReloadShaderManager` 注入及其着色器资源类，仅适用于 1.20.1 渲染栈）、完成 1.21.1 API
迁移与网络层重做、重做体积光束与 Gobo 深度阴影渲染管线并完整适配 **Sodium 0.8 + Iris 1.8 + Complementary 光影**、
恢复追光灯操控视角与全部 73 种烟花发射器俯仰炮管渲染、补全 202 个方块生存掉落表与所有缺失材质/方块状态，并进行了
专用服务器兼容性、全网络包权限校验与内存/渲染性能优化。

**内置汉化：** 本移植版已将简体中文语言文件直接内置进模组 jar
（`assets/theatricalextralights/lang/zh_cn.json`），把游戏语言设为「简体中文」即自动生效，
无需再额外安装任何汉化资源包。

**已知说明：** `1.4.12` 中记录的三项 LED 喷泉问题（光束实体影子穿墙/双影、全屏正对灯光屏幕顶部渲染伪影、
紫黑格子缺失材质/破坏粒子）均已在 **`1.4.12.1` 中全部修复**。其余技术说明：

- 每束活动光束的动态实体阴影最多跟踪 8 个实体（方块遮挡已改用精确的 64×64 光源空间深度阴影图）。
- **Sodium + Iris + Complementary 光影支持：** 自 `1.4.12.2` 起已原生支持在 Iris / Complementary 光影下运行**完整的 Raymarch 体积光束、GPU Gobo 图案投影与 64×64 精确深度阴影**（基于 `AFTER_LEVEL` 后处理管线与精确深度格式拷贝），同时灯体正常投射光影阴影、光束自动跳过光影阴影通道。

如发现新问题，请在本仓库提交 Issue，请勿打扰原作者。
