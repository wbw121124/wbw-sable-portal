# Spike S1b — ImmPtl stencil pass 与 shader 变换时机考证

- 状态：完成（源码考证级；标注 ✗/✓ 的运行时项待 runClient 验证）
- 日期：2026-12-26 · 承接 `spike-s1-render-context.md` 的 R-B/R-C 风险
- 调研对象：本地 ImmPtl Neo 6.0.7 源码 + Sable 2.0.7 上游源码（镜像只读）

## 1. 结论速览

| 风险 | 判定 | 一句话结论 |
|---|---|---|
| **R-B**：Sable Fancy 动态程序能否继承 ImmPtl 前裁剪 | **条件性成立（代码继承 ✓，数值不传播 ✗）** | 变换发生在**编译期**，`glGetShaderSource` 克隆体自带 `gl_ClipDistance` 代码；但 `iportal_ClippingEquation` 的 **uniform 值只写给 vanilla `ShaderInstance`**，Veil 动态程序无人写值 → GL 默认 (0,0,0,0) → 实际不裁剪 |
| **R-C**：Iris 光影下的情况 | **条件性成立（机制同 R-B + Iris 专有缺口）** | Iris 变换同样在**加载期**（transform patch）完成；Iris 存在时 `setShader` 钩子统一 `unset`（值固定 0,0,0,1），Iris 路径靠专用接口写值；Sable 动态程序两条路径都拿不到值，且可能缺 Iris 专有 uniform（有 `SableIrisCompat` 缓冲） |

**修复可行性**：裁剪方程与 Sable 的 `SableTransform` 输出处于同一坐标系（相机相对世界坐标，见 §5.2），因此**只要在动态程序绑定后把 `FrontClipping.getActiveClipPlaneEquationBeforeModelView()` 写进该程序的同名 uniform，前裁剪即可正确生效**——这是 M1 的一个明确、小改动的集成点。

## 2. shader 变换时机（R-B/R-C 的根）

### 2.1 配置加载（一次）

`IPModMainClient:79 → ShaderCodeTransformation.init()` 读取
`assets/immersive_portals/shaders/shader_transformation.yaml`（受 `IPGlobal.enableClippingMechanism` 开关）。

### 2.2 源码变换的三个应用点 —— **全部在加载/编译期**

| 调用点 | 时机 | 覆盖对象 |
|---|---|---|
| `MixinProgram.redirectReadShaderSource`（`@Redirect` `Program.compileShaderInternal` 内 `IOUtils.toString`） | **GL shader 编译前**（每次程序创建） | vanilla 全部 `rendertype_*`、`particle`、`portal_area` |
| `MixinSodiumShaderLoader:32` | Sodium shader 加载期 | `sodium:blocks/block_layer_opaque.vsh` |
| `MixinIrisTransformPatcher:35` | Iris transform-patch 期（shaderpack 管线装配） | `iris_gbuffers_terrain`、`iris_gbuffers_water` |

变换内容（yaml）：在 `void main() {` 后注入
`uniform vec4 iportal_ClippingEquation;` + `gl_ClipDistance[0] = dot(...)`；
terrain 用 `Position+ChunkOffset`（模型矩阵前空间），iris/sodium 用 modelview 变换后空间。

> **结论：编译后的 GL shader 源码已含裁剪代码。`glGetShaderSource()` 取到的即变换后源码
> → Sable `FancySubLevelRenderDispatcher.getDynamicProgram()` 的克隆体天然继承裁剪代码。**

### 2.3 uniform 的注入与写值（决定 R-B 是否成立的关键）

- **注入**：`MixinShaderInstance.onLoadReferences`（`ShaderInstance.updateLocations` HEAD）——
  凡 `shouldAddUniform(name)` 为真的 ShaderInstance，向其 `uniforms` 列表添加
  `iportal_ClippingEquation`（Java 侧 `Uniform` 对象）。
- **写值**（只针对 **vanilla `ShaderInstance`**，经 `RenderSystem.getShader()`）：
  - `MixinRenderSystem_Clipping`（`RenderSystem.setShader` RETURN）：
    非 Iris 时——实体双渲染标志 / 门户天气 → `updateClippingEquationUniformForCurrentShader`，
    **否则一律 `unsetClippingUniform()` → (0,0,0,1)**（安全默认：永不裁剪）；
    **Iris 存在时 → 恒 `unset`**（Iris 走专用通道，见 §2.4）。
  - `MixinLevelRenderer_Optional.onGetShaderInRenderingLayer`（`renderSectionLayer` 内
    `ShaderInstance.apply()` 前）→ 地形层写入 `activeClipPlaneEquationBeforeModelView`。
  - `ViewAreaRenderer:90` → 门面（portal area quad）绘制时写入。
- **方程空间**：`FrontClipping.getClipEquationInner` 以相机为原点（`p - cameraPos`），
  `activeClipPlaneEquationBeforeModelView` = 该方程原样；`...AfterModelView` = 经
  modelView 逆转置变换（给实体等用；注意源码中按实体分支选择的代码已被注释掉，
  实际恒用 before-modelView 版）。

> **R-B 判定依据**：Sable 动态程序经 Veil `program.bind()` 绑定，**不经过
> `RenderSystem.setShader`**，也不在 `renderSectionLayer` 的 `ShaderInstance.apply()`
> 注入点之内 → 三个写值通道全部错过。GL 对未设置的 vec4 uniform 默认 (0,0,0,0)：
> `gl_ClipDistance = 0` → 不触发裁剪（d<0 才裁），**表现为子维度几何不受前裁剪约束**。
> （若值为 (0,0,0,0) 且所有顶点同值，画面不会消失，只是裁剪失效——与"穿墙"症状吻合。）

### 2.4 Iris 专用通道（R-C 细节）

- 渲染器切换：`PortalRenderer.switchToCorrectRenderer()`——
  Iris 光影开 → `IrisPortalRenderer`（`IPGlobal.renderMode=normal`）或
  `IrisCompatibilityPortalRenderer`（compatibility=离屏 FBO 模式）；无光影 → `RendererUsingStencil`。
- `MixinIrisSodiumShader:31`：`context.bindUniformOptional("iportal_ClippingEquation", ...)`
  ——Iris 程序经 Iris 的 uniform 绑定接口持有该 uniform（找不到则日志 "not found"）。
- `IrisPortalRenderer`（334 行）：基于 `SecondaryFrameBuffer[]` 的 deferred FB + stencil 操作
  （`GL_INCR/GL_EQUAL/GL_KEEP`），并按显卡区分 depth→stencil 格式转换策略
  （`useSeparatedStencilFormat = !isNvidia`，注释明确记录 AMD/Nvidia `glCopyImageSubData`
  差异）——这正是上游 PR #71 "Iris depth-buffer format mismatch" 的同一片区域。
- **R-C 判定**：Iris 下裁剪代码在 transform-patch 期进入 gbuffers 源码（加载期 ✓）；
  但 Sable 克隆的动态程序既无人写 `iportal_ClippingEquation`，也可能缺少 Iris 运行期
  uniform（`iris_ModelViewMatrix` 等由 Iris 每帧写给它自己的程序对象）→
  **动态程序在光影下不仅不裁剪，还可能渲染异常**；Sable 侧已有
  `SableIrisCompat.refreshModelMatrices` / `ExtendedShaderMixin` 做 model matrix 刷新
  （说明 Sable 与 Iris 程序存在既定协作路径，动态程序是否被其覆盖需运行时验证）。

## 3. stencil 门户 pass 完整数据流（无光影：`RendererUsingStencil`）

帧内时序（`renderLevel` 内、translucent 之前为门户 pass 窗口）：

```
每帧开始 prepareRendering():
  确保主 RenderTarget 带 stencil（IPPortingLibCompat.setIsStencilEnabled）
  glClearStencil(0); glClear(STENCIL_BUFFER_BIT); glEnable(GL_STENCIL_TEST)

renderLevel(...)  [主世界]
 ├─ ... cutout 渲染 ...
 ├─ @Sheets.translucentCullBlockSheet 调用前 → onBeforeTranslucentRendering
 │    └─ doPortalRendering(modelView):
 │         renderPortals(): 按距相机距离排序逐门 doRenderPortal(portal):
 │          ① renderPortalViewAreaToStencil:
 │             glStencilFunc(GL_EQUAL, 当前层L); glStencilOp(KEEP,KEEP,INCR)
 │             FrontClipping.updateInnerClipping(modelView)   // 写方程 + glEnable(GL_CLIP_PLANE0)
 │             ViewAreaRenderer.renderPortalArea(...)         // 画门面quad → 通过处 stencil=L+1
 │             PortalRenderInfo.renderAndDecideVisibility(...) // 遮挡查询（时序相干预测）
 │          ② 不可见 → 恢复 stencil 状态，跳过
 │          ③ PortalRendering.pushPortalLayer(portal)          // 层 L+1，激活裁剪面/镜像剔除
 │          ④ clearDepthOfThePortalViewArea: 仅在 stencil==L 区域内把 depth 写成 1（关颜色写）
 │          ⑤ setStencilStateForWorldRendering: glStencilFunc(GL_EQUAL, L+1)  // 只在门内画
 │          ⑥ renderPortalContent(portal)  ★递归世界渲染，见 §4★
 │          ⑦ popPortalLayer（先于 depth 恢复，供 ViewAreaRenderer 裁剪）
 │          ⑧ restoreDepthOfPortalViewArea: 以 stencil==L+1 写回门面深度（带裁剪）
 │          ⑨ clampStencilValue(L): 把 >L 的 stencil 压回 L（屏幕三角形、关颜色/深度写）
 │    外层（不在门户内）→ myFinishRendering(): 禁 stencil 测试
 ├─ translucent 渲染（若在门户内容内，stencil==L 限制绘制区域）
 └─ RETURN → onAfterTranslucentRendering
```

- 层语义：stencil 值 = 门户递归层号；`gl_ClipDistance` 前裁剪保证门内容不越过门面平面。
- **Iris 光影开时同一时序改由 `IrisPortalRenderer` 执行**（secondary deferred FB 上做等价
  stencil 操作，深度/stencil 格式按显卡适配）——数据流同构，实现载体不同。

## 4. 门户内容渲染（§3-⑥ 的内部）

`PortalRenderer.renderPortalContent(portal)`：

1. 层深检查（>maxPortalLayer 则停，套娃深度上限）；
2. `ClientWorldLoader.getWorld(portal.getDestDim())` 取目标世界；
3. `PortalRendering.onBeginPortalWorldRendering()`（层 L+1、激活裁剪面）；
4. 构造 `WorldRenderInfo`（目标世界、**门户变换后的相机位置**、渲染距离、不渲染手等）
   → `MyGameRenderer.renderWorldNew`：
   - `WorldRenderInfo.pushRenderInfo`（上下文栈）；
   - `switchAndRenderTheWorld`：**保存并切换** `client.level`、`client.levelRenderer`
     （每维度独立 renderer，见 `WORLD_RENDERER_MAP`）、相机、光照图、frustum、
     modelView/projection、**Sodium 上下文（`SodiumInterface.createNewContext` 新建+切换）**、
     **Iris pipeline（`IrisInterface.setPipeline`）**、次级 RenderBuffers（避免 "Already Building"）；
   - **`client.gameRenderer.renderLevel(timer)` 重入** ← Sable 全部 LevelRenderer 钩子在此触发；
   - finally 恢复全部状态 + `WorldRenderInfo.popRenderInfo`。
5. `PortalRendering.onEndPortalWorldRendering()`、恢复视口。

备用路径 `ClientWorldLoader.withSwitchedWorld(world, fn)`（网络包重定向用）：
try/finally 切换 `CLIENT.level`、`particleEngine`、`CLIENT.levelRenderer`、
`networkHandler` 世界并恢复——语义与上述一致。

> **对 Sable 的意义**：重入发生时，(a) 执行的 LevelRenderer 属于**目标维度**（其 `level`
> 字段即目标世界）→ Sable 的 plot 容器取对；(b) camera/modelView/projection 均为门户
> 变换后的值 → Sable 钩子的全部入参天然正确；(c) 递归层由 `PortalRendering` 栈管理，
> Sable 无需感知。

## 5. Sable 钩子在门户 pass 中的行为对照

| Sable 钩子 | 门户 pass 中 | 说明 |
|---|---|---|
| `renderLevel@constantAmbientLight → renderAfterSections` | ✓ 触发 | Fancy 实现为空，无影响 |
| `compileSections TAIL` | 取决于其调用来源（Q2） | 即便触发，入参 camera=门户相机 ✓ |
| `setupRender@"update" → updateCulling` | **vanilla 路径 ✗ 被跳过** | ImmPtl `onSetupTerrainBegin` HEAD-cancel（承接 S1 的 R-A）；Sodium/Iris-shadow 路径不 cancel → 触发 |
| `renderSectionLayer@ShaderInstance.clear → dispatcher.renderSectionLayer` | ✓ 触发 | modelView/projection=门户变换值；`SableTransform = renderPose.position() - camera`（门户相机）✓ |
| 动态程序裁剪 | **代码 ✓ / 数值 ✗** | §1、§2.3 |

### 5.1 坐标空间核对（修复可行性的依据）

- vanilla 地形裁剪：`dot(Position + ChunkOffset, eq_beforeModelView)`——
  `Position+ChunkOffset` = 相机相对世界坐标；
- Sable 动态程序：顶点 = `SableTransform × unpack(局部)`，其中
  `SableTransform = (renderPos - camera) + 旋转`（FancySubLevelRenderDispatcher.renderSectionLayer）
  = 同样是**相机相对世界坐标**；
- → 把 `FrontClipping.activeClipPlaneEquationBeforeModelView` 写入动态程序的
  `iportal_ClippingEquation` 即可得到与 vanilla 完全一致的裁剪语义。

### 5.2 但还有一个前提（编译期）

Sable 的 `FancySubLevelShaderProcessor` 对克隆源码做 GLSL AST 级改写：
移除全部 `in` 字段 → include `fancy_sublevel_vertex` → main 头部插入 `_sable_unpack()`。
ImmPtl 注入的裁剪行位于 main 体内（引用 `Position`/`ChunkOffset` 或 iris 的
`getVertexPosition()`）——**该行是否在改写后仍可编译（依赖 `fancy_sublevel_vertex`
是否提供同名符号）属源码级未知，标记为 Q3**。若编译失败，Veil 动态程序创建失败 →
`getDynamicProgram` 返回 null → 该层渲染整体跳过（症状是子维度方块不画，与"穿墙"不同，
容易区分）。

## 6. 子维度方块实体（BER）在门户视角的渲染路径

**路径 A — vanilla 分发器（明确可用）**：
`mixin/sublevel_render/block_entity_render/LevelRendererMixin`（无条件 LevelRenderer mixin）：

- `@WrapOperation` 包住 `renderLevel` 内 `BlockEntityRenderDispatcher.render`（ordinal=1）：
  `Sable.HELPER.getContainingClient(be)` 命中子维度 → 撤销 vanilla 平移，
  施加 `subLevelRenderData.getTransformation(cameraPosition)`（**入参 camera 即门户相机 ✓**），
  经 `VanillaSubLevelBlockEntityRenderer.renderSingleBE` 绘制，并给 dispatcher 设置
  变换后的相机位置；
- `sable$preRenderBEs`（`globalBlockEntities` 字段读取前）→
  `dispatcher.renderBlockEntities(sublevels, ..., cameraPos, ...)`。

**路径 B — Fancy 分发器（存在缺口，标记 Q1）**：

- `FancySubLevelRenderDispatcher.renderBlockEntities` 是 **TODO 空实现**；
- Fancy 的 `CompiledSection` 持有 `renderableBlockEntities` 列表（**未烘入 quad 层**，
  与 vanilla 区块编译语义一致），`SubLevelMeshBuilder` 接收了
  `BlockEntityRenderDispatcher`（疑用于烘焙部分 BE 几何）；
- **每帧渲染这些 `renderableBlockEntities` 的消费者在已读源码中未找到** → Q1（待查
  `FancySubLevelCommandBuilder` 或其他路径；若确无，则 Fancy 下动态 BE 不渲染，
  属上游缺陷，M1 需绕开或自行补渲染钩子）。

**跨门实体（非 BE，供对照）**：`CrossPortalEntityRenderer` 在 `renderLevel` 的
cutout 后/实体批次前后被调（`onBeginRenderingEntitiesAndBlockEntities`、
`before/afterRenderingEntity`、`onEndRenderingEntitiesAndBlockEntities`），
以 `isRenderingEntityNormally` / `isRenderingEntityProjection` 标志驱动
`MixinRenderSystem_Clipping` 的 uniform 分支——跨门实体双次渲染（门外一次 + 门内带
平面裁剪一次）。子维度实体是否被其纳入同样取决于 `getContaining` 投影（S2 范围）。

## 7. 对 M1 集成设计的建议

1. **前裁剪同步（R-B 修复点，最高优先级）**：
   我们不能改 Sable jar → 用**自有 mixin** 注入
   `FancySubLevelRenderDispatcher.renderSectionLayer`（或其 `program.bind()` 之后的位置）：
   若 `PortalRendering.isRendering()` 且程序含 `iportal_ClippingEquation` uniform，
   将 `FrontClipping.getActiveClipPlaneEquationBeforeModelView()` 写入
   （Veil `ShaderUniform.set(float...)`）；非门户 pass 写 (0,0,0,1) 与上游语义一致。
   同理检查 `VanillaSubLevelRenderDispatcher`（若它也走 Veil 程序）。
2. **R-C（Iris）**：同一 mixin 覆盖 Iris 场景；另立运行时验证项——动态程序在
   shaderpack 下是否缺 Iris uniform（观察症状：子维度在光影下全黑/错位 → 需接
   `SableIrisCompat` 协作路径）。
3. **R-A（culling）**：vanilla 路径下门户 pass 跳过 `updateCulling` → 若实测子维度
   在门内缺块，集成层在 `renderPortalContent` 前手动触发一次
   `dispatcher.updateCulling(sublevels, 门户相机, frustum, ...)`（公开 API，可直调）。
4. **验证场景（runClient）**：
   - 门贴着子维度墙面放 → 走近门，观察墙后/门侧子维度几何是否越过门面平面（R-B）；
   - 开/关 shaderpack（BSL/Complementary）重复（R-C）；
   - 门内放子维度箱子（动态 BE）→ 观察渲染（Q1）；
   - 套娃门内嵌套子维度 → 逐层（stencil 层语义）。

## 8. 待查项清单

| # | 问题 | 查法 |
|---|---|---|
| Q1 | Fancy 路径子维度动态 BE 的每帧渲染消费者 | 读 `FancySubLevelCommandBuilder`、grep Sable `renderableBlockEntities` 消费点 |
| Q2 | `compileSections` 在1.21.1 的调用来源（是否在被 cancel 的 `setupRender` 内） | 读 LevelRenderer 反编译/上游源码 |
| Q3 | `FancySubLevelShaderProcessor` 改写后，ImmPtl 注入的裁剪行能否编译 | 运行时：看 Veil 动态程序创建日志/着色器编译错误 |
| Q4 | Iris 下动态程序的 uniform 完整性（`SableIrisCompat` 是否覆盖动态程序） | 运行时：开光影观察子维度渲染 |
