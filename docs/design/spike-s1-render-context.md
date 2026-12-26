# Spike S1 — ImmPtl × Sable 渲染上下文协作

- 状态：初步结论（待 runClient 运行时验证）
- 日期：2026-12-26
- 涉及：ImmPtl Neo 6.0.7（本地）+ Sable 2.0.7（上游源码只读调研）

## 1. 已确认的结构事实

### 1.1 ImmPtl 侧

- **每维度独立 `LevelRenderer`**：`ClientWorldLoader` 维护 `WORLD_RENDERER_MAP`，
  `withSwitchedWorld(world, ...)` 切换 `CLIENT.level` **和** `CLIENT.levelRenderer`。
  → 门户渲染另一维度时，目标维度的 LevelRenderer 连同其 `level` 字段一起生效。
- `MixinLevelRenderer` 对 `renderLevel` 多点注入：
  - translucent 前：`IPCGlobal.renderer.onBeforeTranslucentRendering`（stencil 门户 pass 入口）
  - `renderSectionLayer` 前后：`FrontClipping.setupInnerClipping/disableClipping`
    （gl_ClipDistance 前裁剪 + 镜像奇偶面剔除 + depth clamp）
  - 天气、天空、实体、发光实体等均有上下文感知分支（`WorldRenderInfo.isRendering()` /
    `PortalRendering.isRendering()`）。
- **前裁剪机制 = shader 源码变换**（`shader_transformation.yaml`，加载期改写 vanilla
  顶点着色器注入 gl_ClipDistance）+ 运行期裁剪面状态。
- 地形 setup 覆盖：`ip_allowOverrideTerrainSetup() == !Sodium && !IrisShadow` 时，
  门户渲染中 **在 HEAD 取消 `setupRender`** 并改用 `VisibleSectionDiscovery`。

### 1.2 Sable 侧（`mixin/sublevel_render/*`，priority 1002）

| 注入点 | 行为 | 参数来源 |
|---|---|---|
| `allChanged` TAIL | dispatcher.rebuild | — |
| `renderLevel` @constantAmbientLight | `renderAfterSections` | camera/modelView/projection |
| `compileSections` TAIL | 逐子维度编译区块 | `this.level` + camera |
| `setupRender` @"update" | `dispatcher.updateCulling`（子维度遮挡图） | 传入 camera/frustum |
| `renderSectionLayer` @ShaderInstance.clear | `dispatcher.renderSectionLayer` | renderType/shader/modelView/projection |
| `renderSectionLayer` TAIL | Veil layered RenderType 分层 | 同上 |
| `isSectionCompiled` | plot 坐标感知 | `this.level` |

- **FancySubLevelRenderDispatcher**（默认 GPU 路径）：
  - `getDynamicProgram(vanillaShader)`：**抓取当前 vanilla ShaderInstance 的 GL 源码**
    （`glGetShaderSource`）→ Veil `createDynamicProgram` 克隆缓存 →
    设置 `SableTransform`（子维度位姿相对相机）→ 以相同 modelView/projection 直接绘制。
  - `renderAfterSections`、`renderBlockEntities` 为空/TODO。
  - culling 用 `renderPose.transformPositionInverse(camera)` 求子维度内相机位。
- **Sodium 路径**：`impl/sodium` mixin 仅 `@Overwrite isSectionCompiled`——
  说明 Sodium 下子维度渲染不走 vanilla `renderSectionLayer` 主体（待查其渲染入口）。

## 2. 结构性结论

**兼容面良好**：Sable 的钩子全部由 ImmPtl 门户 pass 已经变换过的参数驱动
（相机、modelView/projection、目标维度的 level/LevelRenderer），
理论上门户重入 `renderLevel` 时子维度会随门户视角正确出图。

## 3. 风险假设（M1 运行时逐条验证）

- **R-A（vanilla 路径 culling 被跳过）**：ImmPtl 在门户渲染中 HEAD-cancel
  `setupRender` → Sable 的 `updateCulling` 注入不触发 → 子维度遮挡数据停留在主视角
  → 门户内子维度可能缺块/过绘。**待验证**（可能因每帧主视角已更新而可接受）。
- **R-B（前裁剪继承）**：Fancy 动态程序克隆的是**已编译**的 vanilla shader 源码；
  若 ImmPtl 的裁剪变换发生在加载期，克隆体自带 gl_ClipDistance ✓；
  若发生在运行期（Uniform/状态），克隆体可能缺失 → 门墙后子维度几何穿墙。**待验证**。
- **R-C（Iris 下的动态程序）**：shaderpack 生效时 vanilla ShaderInstance 被
  Iris ExtendedShader 替代，克隆其源码可能丢失 gbuffer 定制（Sable 已有
  `ExtendedShaderMixin`/`SableIrisCompat` 处理 model matrix 刷新）。**待验证**。
- **R-D（Sodium 下子维度渲染入口）**：`impl/sodium` 只有 isSectionCompiled；
  Fancy 渲染如何在 Sodium 下被触发需继续查证（可能经 base mixin 或 Sodium 内部钩子）。
- **R-E（门随结构移动）**：门实体若位于子维度 plot 坐标，ImmPtl 的传送/渲染
  变换使用全局坐标 → 需要 S2 位姿投影（SableCompanion.projectOutOfSubLevel 等）。

## 4. 下一步（M1）

1. 继续读：`SubLevelRenderDispatcher` 接口、`sublevel_render/block_entity_render`、
   ImmPtl `ClientWorldLoader.withSwitchedWorld` 全文、`PortalRenderer`（stencil pass）。
2. dev 环境：Modrinth 拉取 Sable mod jar 进 runClient，搭"移动结构上的门"场景验证 R-A/B/C。
3. 依验证结果设计集成点（预计：Sable culling 上下文回调 + 必要时的 shader 变换同步）。
