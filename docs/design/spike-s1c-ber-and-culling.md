# Spike S1c — Q1（Fancy BER 消费链）+ R-A（门户 pass 中 Sable culling 数据流）

- 状态：完成（静态分析级，标注"待运行时"的项除外）
- 日期：2026-12-26 · 承接 `spike-s1b-stencil-shader.md` §7/§8 的 Q1、R-A
- 资料：本地 ImmPtl Neo 6.0.7 源码 + NeoForm 1.21.1 反编译产物 +
  Sable **2.0.7 sources jar**（`maven.ryanhcode.dev:dev.ryanhcode.sable:sable-common-1.21.1:2.0.7:sources`，全 jar 内存 grep）

## 0. 结论速览

| 项 | 判定 | 一句话 |
|---|---|---|
| **Q1**（Fancy 下子维度 BER 谁画） | **前提坍塌 → 实际无缺口** | Fancy 渲染器在 Sable 2.0.7 中是**不可达死代码**（零构造点、不在 `SelectedRenderer` 枚举中）；实际运行的两个 dispatcher 均继承 `VanillaSubLevelRenderDispatcher`，其 `renderBlockEntities` **有完整实现**，子维度 BE（普通 + off-screen 两条链）在门户视角同样可用 |
| **R-A**（ImmPtl cancel `setupRender` 跳过 Sable culling） | **不成立为 bug（零影响）** | 两个可达 dispatcher 的 `updateCulling` 都是 **TODO 空实现**，被跳过的注入本来就不产生数据；子维度区块渲染本身无 section 级遮挡剔除（全画），不存在"可见集过时导致缺块"；`compileSections`（renderLevel 独立调用）不受 cancel 影响 |

> ⚠️ **修正 S1/S1b 的一个假设**：此前认为"Fancy 是 Sable 默认 GPU 渲染路径"——**错误**。
> Fancy 全套管线（`FancySubLevelRenderDispatcher`、`FancySubLevelRenderData`、
> `FancySubLevelOcclusionData`、`FancySubLevelSectionCompiler`）在 2.0.7 中无任何构造/选择入口，
> 属 WIP 死代码。**条件性结论**：仅当 Sable 未来把 Fancy 加入枚举并启用时，Q1 的缺口与
> R-A 的影响面才需重新处理（见 §1.4、§2.4）。

## 1. Q1 — 子维度方块实体渲染消费链

### 1.1 渲染器选择拓扑（Fancy 不可达的证据）

`dev/ryanhcode/sable/sublevel/render/SubLevelRenderer.java`（sources jar）：

- `L18-34`：静态初始化遍历 `SelectedRenderer.values()` 取第一个 `isSupported()` 作为 `DEFAULT`；
- `L77-104`：枚举**只有两个值**——
  - `VANILLA`（`isSupported = !SodiumCompat.isLoaded()` → `new VanillaSubLevelRenderDispatcher()`，L78-88）
  - `SODIUM_REACHAROUND`（Sodium 存在时 → `new ReachAroundSubLevelRenderDispatcher()`，L89-99）
- `SableClientConfig.java:55`：配置项 `sub_level_renderer` 的取值域 =
  `Arrays.stream(SelectedRenderer.values())` —— **配置也无法选到 Fancy**；
- 全 jar grep `FancySubLevelRenderDispatcher`：仅 `FancySubLevelRenderDispatcher.java:46`（类声明）
  与 `:57`（构造器声明），**零调用点**；grep `setImpl(` 仅 `SableClientConfig.java:89`（配置回调）。

**结论：2.0.7 实际运行的 dispatcher ∈ {VANILLA, SODIUM_REACHAROUND}，二者渲染数据类型都是
`VanillaChunkedSubLevelRenderData` / `VanillaSingleSubLevelRenderData`。**

`ReachAroundSubLevelRenderDispatcher.java`（sources jar）：
- `L16`：`extends VanillaSubLevelRenderDispatcher` —— **继承其全部渲染/BE 方法**；
- `L27-41`：自建一个 `SectionRenderDispatcher`（`L32-34` 构造时传入主 `levelRenderer`）编译子维度区块
  （"绕开" Sodium 的区块编译管线）；
- `L53-63`：`createRenderData` 返回 `VanillaChunkedSubLevelRenderData`（同 vanilla）。

### 1.2 实际 BE 渲染链（两条，均在 `renderLevel` 上 → 门户视角天然可用）

**链 A — 普通子维度 BE**（`shouldRenderOffScreen == false`）：

1. 子维度区块经 MC `SectionCompiler`（vanilla）或自建 `SectionRenderDispatcher`（ReachAround）编译；
   `SectionCompiler.handleBlockEntity`（本地反编译 `chunk/SectionCompiler.java:129-138`）分流：
   普通 BE → `results.blockEntities`（:135，注释 "Neo: Fix MC-112730"）→ 进
   `CompiledSection` 的 BE 列表（`chunk/SectionRenderDispatcher.java:283 getRenderableBlockEntities`）。
2. **注意**：主 `renderLevel` 的 L1055-1086 区块 BE 循环遍历 `this.visibleSections` ——
   子维度 section 位于 plot 极值坐标，**不在** MC 可见集 → 该循环不渲染子维度普通 BE。
3. 因此靠 Sable 注入：`mixin/sublevel_render/block_entity_render/LevelRendererMixin.java`
   `sable$preRenderBEs`（`L96-101`，`@Inject renderLevel @ FIELD globalBlockEntities BEFORE`）
   → `SubLevelRenderDispatcher.get().renderBlockEntities(sublevels, sable$subLevelBlockEntityRenderer, cameraPos, ...)`
   → **`VanillaSubLevelRenderDispatcher.renderBlockEntities`（sources jar `VanillaSubLevelRenderDispatcher.java:219-255`）**：
   遍历每个 sublevel → `data.getTransformation(cameraX,Y,Z)`（**入参即 renderLevel 的 camera，门户 pass 中=门户相机 ✓**）
   → `chunkedRenderData.allRenderSections()` → `renderSection.getCompiled().getRenderableBlockEntities()`（:241，MC 原生方法）
   → `blockEntityRenderer.renderBlockEntities(...)`（:243）。

**链 B — off-screen 子维度 BE**（`shouldRenderOffScreen == true`，如信标光柱类）：

1. 编译分流：`SectionCompiler.java:132-133` → `results.globalBlockEntities`；
   `SectionRenderDispatcher.java:559/566`（编译完成回调）→ `L462-473 updateGlobalBlockEntities`
   → **`LevelRenderer.updateGlobalBlockEntities`（本地反编译 `LevelRenderer.java:3617-3622`）**
   → 主 `globalBlockEntities` 集合（ReachAround 自建 dispatcher 的 `renderer` 字段=主 levelRenderer，
   `ReachAround...java:33/59-60` → 同样汇入主集合）。
2. `renderLevel` L1088-1100 遍历 `globalBlockEntities` → L1097
   `this.blockEntityRenderDispatcher.render(blockentity, ...)` —— 这是 renderLevel 内该调用的
   **ordinal=1**（ordinal=0 在 L1082，区块循环内）。
3. **Sable `@WrapOperation ordinal=1` 拦截**（`block_entity_render/LevelRendererMixin.java:66`）：
   `Sable.HELPER.getContainingClient(blockEntity)` 命中子维度 → 撤销 vanilla 平移、
   施加 `subLevelRenderData.getTransformation(cameraPosition)`、经
   `VanillaSubLevelBlockEntityRenderer.renderSingleBE` 渲染（见 S1b §6）。

**链 A/B 互斥性（无双重渲染）**：编译期 `handleBlockEntity` 已把 off-screen BE 分流出
`results.blockEntities` → 链 A 遍历的 compiled 列表不含 off-screen BE；链 B 只收 off-screen BE。
静态自洽，无重叠（**待运行时**：`getContainingClient` 对链 B 的判定与坐标投影一致性）。

**门户视角可用性**：两条链都挂在 `renderLevel` 方法体上，ImmPtl 门户 pass 通过
`MyGameRenderer.switchAndRenderTheWorld` 重入 `gameRenderer.renderLevel`（S1b §4）时
**同样触发**，且入参 camera = 门户变换后的相机 → **子维度 BE 在门户视角正确渲染 ✓**。

### 1.3 Fancy 死代码中的三个缺口（仅作未来风险备案）

若 Sable 未来启用 Fancy（加入 `SelectedRenderer`）：

1. `FancySubLevelRenderDispatcher.renderBlockEntities` = **TODO 空**（sources jar `:295`）→
   链 A 断裂（`sable$preRenderBEs` 调了个空）；
2. `FancySubLevelSectionCompiler.CompiledSection.getRenderableBlockEntities()`（`:201-203`）
   **全 jar 零消费者**（唯一同名调用点 `VanillaSubLevelRenderDispatcher:241` 操作的是 MC 原生
   `SectionRenderDispatcher.CompiledSection`，类不同）；
3. `SubLevelMeshBuilder.handleBlockEntity`（`:248-257`）同样分流到 `results.globalBlockEntities`，
   但 `FancySubLevelSectionCompiler.create`（`:166-182`）**只 `addAll(results.blockEntities)`（:170），
   `results.globalBlockEntities` 被丢弃** → 链 B 也断裂（且 Fancy 编译不走 MC SectionCompiler，
   不会汇入主 `globalBlockEntities`）。

→ Fancy 启用时子维度 BE **全部不渲染**，需上游补 `renderBlockEntities` 或集成层自挂渲染钩子。

### 1.4 Q1 结论

- **2.0.7 实际可达路径：子维度 BE 渲染完整（链 A + 链 B），门户视角可用，静态无双重渲染**；
- Fancy 分支 = 死代码，其 BER 缺口**当前不可触发**，记为"启用即需处理"的条件性风险；
- **待运行时验证**：dev 环境在门内/门前放子维度箱子与信标（分别覆盖链 A/B），开第三人称与
  门户嵌套各看一次（spike-s1b §8 场景 3 扩展）。

## 2. R-A — 门户 pass 中 Sable culling 数据流

### 2.1 ImmPtl 的 cancel 机制与调用顺序（本地反编译证据）

`LevelRenderer.java`（NeoForm unzipSources，1.21.1）：

- `L921 renderLevel` 开头：**`L968 this.setupRender(camera, frustum, flag, spectator)`** →
  **`L970 this.compileSections(camera)`**（两个**独立**调用）；
- `setupRender` 体（`L815-872`）：`L835 sectionRenderDispatcher.setCamera` →
  `L849 profiler.popPush("update")`（Sable vanilla mixin 的注入锚点，确认存在）→
  `L850 if (!hasCapturedFrustum)` 内才做 MC `sectionOcclusionGraph.update`（`L860`）；
- 后续：`L972-976` solid/cutout 层 → `L1055` 区块 BE → `L1088` global BE →
  **`L1168 endBatch(Sheets.translucentCullBlockSheet())` = ImmPtl 门户 pass 注入点**
  （`MixinLevelRenderer.onMyBeforeTranslucentRendering`）→ `L1184` translucent 层。

**同帧顺序（主视角 renderLevel 一次调用内）**：
`setupRender(L968，Sable culling 注入在此)` → … → `门户 pass(L1168)` → translucent。
即：**主视角的 culling 更新必然先于门户 pass**。

ImmPtl 的 cancel（`MixinLevelRenderer.java:254-283`）：
`@Inject(setupRender, HEAD, cancellable)`，条件 `WorldRenderInfo.isRendering() && ip_allowOverrideTerrainSetup()`
（`L280-283`：`!Sodium && !IrisShadow`）→ **vanilla 路径下门户 pass 内整个 `setupRender` 不执行**
→ Sable `sable$cull` 注入（`@INVOKE_STRING popPush("update")`）不触发；
**Sodium 存在时不 cancel** → `setupRender` 正常执行（Sodium 将其接管为 `SodiumWorldRenderer.setupTerrain`）。

### 2.2 Sable 的 culling 调用点与实现（sources jar 证据）

| 注入点 | 文件:行 | 触发条件 | 实现 |
|---|---|---|---|
| `setupRender @ popPush("update")` | `impl/vanilla/LevelRendererMixin.java:67-75`（`hasCapturedFrustum` 时早退） | **无 Sodium 路径**；ImmPtl 门户 pass 中被 HEAD-cancel 跳过 | `dispatcher.updateCulling(...)` |
| `SodiumWorldRenderer.setupTerrain @ markGraphDirty` | `impl/sodium/SodiumWorldRendererMixin.java:66` | **Sodium 路径**；ImmPtl 不 cancel → 门户 pass 中**会触发**（frustum 取 `minecraft.levelRenderer.cullingFrustum`，门户 pass 中 levelRenderer 已切换为目标维度 renderer） | 同上 |
| `SodiumWorldRenderer.setupTerrain @ TAIL` | 同文件 `:71-83`（compileSections + preRenderChunks） | 同上，门户 pass 中触发 | — |

而 **`updateCulling` 的实现**：

- `VanillaSubLevelRenderDispatcher.java:131-133`：
  ```java
  public void updateCulling(...) {
      // TODO
  }
  ```
- `ReachAroundSubLevelRenderDispatcher extends VanillaSubLevelRenderDispatcher`
  （`ReachAround...java:16`）→ **继承同一个 TODO 空实现**；
- 唯一有实现的是 `FancySubLevelRenderDispatcher.updateCulling`（`:197`，更新
  `FancySubLevelOcclusionData`）——** Fancy 不可达（§1.1）**。

### 2.3 子维度区块的实际可见性行为

`VanillaChunkedSubLevelRenderData.renderChunkedSubLevel`（sources jar `:286-338`）：

- 遍历 `allRenderSections` → `:337-338 if (renderSection.getCompiled().isEmpty(layer)) continue`
  ——**仅按"该层是否为空"过滤，无视锥/遮挡剔除**；
- 相机/位姿变换（`transform`，`:317-327`）以传入的 `camX/Y/Z`（门户 pass 中=门户相机 ✓）；
- 即：**2.0.7 的子维度区块 = 已编译即全画**（无 section 级可见集）。

`compileSections`（`L970`）是 `renderLevel` 内 `setupRender` 之后的**独立调用**，
ImmPtl 只 cancel `setupRender` → 门户 pass 中 `compileSections` 仍执行 →
Sable `sable$compileSections`（`impl/vanilla/LevelRendererMixin`，`compileSections` TAIL）
以**门户相机**驱动子维度区块编译距离排序 ✓（`FancySubLevelRenderData.compileSections` 同理，死代码不计）。

### 2.4 R-A 结论

1. **被跳过的 `updateCulling` 在两个可达 dispatcher 中都是 TODO 空实现 → 跳过 = 零行为差异
   → R-A 在 Sable 2.0.7 上不构成 bug**。
2. 子维度渲染无"可见集"概念（全画），因此也不存在"门户视角用了主视角的过时可见集 → 缺块穿帮"
   这一失效模式——主视角每帧先更新的前提（§2.1）甚至不再需要被引用。
3. 保留的**条件性影响面**（仅当 Fancy 启用）：
   - `FancySubLevelOcclusionData.update` 的可见集与 `hasLayer(renderType)` 计数停留在主视角结果 →
     门户视角中子维度可能缺 section / 整层消失（缺块，非过绘）；
   - 届时的修复与 R-B 同址：在门户 pass 内补一次
     `dispatcher.updateCulling(sublevels, 门户相机, 门户frustum, ...)`（公开接口，可直调；
     时机建议挂在 `renderPortalContent` 前或利用 ImmPtl `WorldRenderInfo.isRendering()` 门控的
     自有 mixin）。
4. **待运行时**（低优先级，因静态已判定零影响）：dev 环境开 Sodium / 关 Sodium 各过一次门，
   确认无回归即可关闭本风险。

### 2.5 附带确认的无关项（供 M1 参考）

- 门户 pass 中 `setupRender` 被跳过还意味着 MC `sectionRenderDispatcher.setCamera`（`L835`）
  不执行——ImmPtl 已在 `MixinLevelRenderer_Optional.onSetChunkBuilderCameraPosition`（`:53-70`）
  与 `onSetupTerrainBegin` 的替代逻辑中处理主 level 部分；子维度编译相机由
  `sable$compileSections` 自带（§2.3），不受影响。
- Sodium 路径门户 pass 中 `SodiumWorldRenderer.setupTerrain` 触发 → `sable$markGraphDirty`
  用 `minecraft.levelRenderer.cullingFrustum`——该字段在门户 pass 中属于**目标维度 renderer**，
  frustum 是否已按门户相机重建取决于 ImmPtl 的 Sodium 上下文切换时序，静态无法定论
  （因 `updateCulling` 为空而无实际后果，仅记录）。

## 3. 证据索引

**本地**（`build/neoForm/.../unzipSources/`）：
`LevelRenderer.java` L176、L815-872、L968/L970、L1055-1086（L1082 ordinal=0）、
L1088-1100（L1097 ordinal=1）、L3617-3622；
`chunk/SectionCompiler.java` L129-138、L142；
`chunk/SectionRenderDispatcher.java` L283、L462-473、L559/L566。
ImmPtl：`MixinLevelRenderer.java` L254-283、`MixinLevelRenderer_Optional.java` L53-70。

**Sable 2.0.7 sources jar**（坐标见文首）：
`sublevel/render/SubLevelRenderer.java` L18-37/L77-104；
`SableClientConfig.java` L55/L89；
`sublevel/render/dispatcher/{FancySubLevelRenderDispatcher(46,57,197,295),VanillaSubLevelRenderDispatcher(131-133,219-255),ReachAroundSubLevelRenderDispatcher(16,27-41,53-63)}；
`mixin/sublevel_render/block_entity_render/LevelRendererMixin.java` L66、L96-101；
`mixin/sublevel_render/impl/vanilla/LevelRendererMixin.java` L67-75；
`mixin/sublevel_render/impl/sodium/SodiumWorldRendererMixin.java` L66、L71-83；
`sublevel/render/vanilla/VanillaChunkedSubLevelRenderData.java` L286-338；
`sublevel/render/fancy/{FancySubLevelSectionCompiler(166-182,201),SubLevelMeshBuilder(248-257,275-288)}。

## 4. 对 M1 的建议

1. **Q1、R-A 均可从 M1 阻塞项降级为"运行时冒烟确认项"**：M1 实施设计（task-5）中
   "BER Fancy 路径 TODO 处理决定"可直接采纳——**验证 vanilla 两链即可，Fancy 列为已知限制/未来风险**；
   "R-A 缓解方案"可简化为**无需代码处理**（保留一条开/关 Sodium 的过门冒烟）。
2. M1 真正的渲染集成重心仍是 S1b 的 **R-B（前裁剪 uniform 同步）** 与 R-C（Iris）。
3. S1/S1b 文档中"Fancy=默认 GPU 路径"的表述需按 §0 修正（已在本文档明确，M1 设计引用时以本文为准）。
