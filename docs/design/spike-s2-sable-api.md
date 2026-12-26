# Spike S2：Sable API 调研（位姿投影 / 气压查询 / 受力入口）

> 调研对象：Sable `main` 分支（repo `ryanhcode/sable`，commit `b3ce94b2`）与 Sable Companion `main`（`ryanhcode/sable-companion`），以及 Create Aeronautics（`Creators-of-Aeronautics/Simulated-Project`）。
> 资料获取：GitHub 直连被拦截，全部经 `cdn.jsdmirror.com/gh/...` 与 `gh-proxy.com/https://api.github.com/...`、`gh-proxy.com/https://raw.githubusercontent.com/...` 镜像抓取源码原文。
> 目标：为 M1（坐标投影）与 M3（风系统）确定三个 API 入口的确切调用路径，给出可直接编码的模板。

## 0. 结论速览

| # | 入口 | 确切调用路径 | 状态 |
|---|------|-------------|------|
| 1 | 位姿投影 | `dev.ryanhcode.sable.companion.SableCompanion.INSTANCE`（= `Sable.HELPER`）→ `projectOutOfSubLevel(level, pos)` / `getContaining(level, pos)` / `distanceSquaredWithSubLevels(...)`；位姿本体 `SubLevelAccess.logicalPose()/lastPose()`，客户端渲染 `ClientSubLevelAccess.renderPose()` | 确定 |
| 2 | 气压查询 | `dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getAirPressure(Level, Vector3dc)`（服务端/客户端同一个静态入口）；查询前必须把点投影到全局坐标 | 确定 |
| 3 | 受力入口 | NeoForge 总线 `ForgeSablePrePhysicsTickEvent`（每 physics substep 触发）→ `ServerSubLevel.getOrCreateQueuedForceGroup(ForceGroup)` → `QueuedForceGroup.applyAndRecordPointForce(plot局部点, plot局部力)`；或立即式 `RigidBodyHandle.applyImpulseAtPoint(plot局部点, plot局部力)` | 确定（单位换算见不确定项 U1） |

---

## 1. 位姿投影（M1：门实体位于子维度内时的投影）

### 1.1 类型与来源

- `dev.ryanhcode.sable.companion.SubLevelAccess`（sable-companion 库，只读接口）：
  - `Pose3dc logicalPose()` —— 当前 tick 位姿（plot 局部 → 全局）；
  - `Pose3dc lastPose()` —— 上一 tick 位姿；
  - `BoundingBox3dc boundingBox()` —— 全局包围盒（客户端为扫掠盒 sweptBounds）；
  - `UUID getUniqueId()`、`String getName()`。
- `dev.ryanhcode.sable.companion.ClientSubLevelAccess extends SubLevelAccess`（**仅客户端**）：
  - `Pose3dc renderPose()` —— 当前帧 partial-tick 的渲染位姿；
  - `Pose3dc renderPose(float partialTick)`。
  - 实现（`sable/sublevel/ClientSubLevel.renderPose(pt)`）：`renderPose = lastPose` 起步，对 position/orientation/rotationPoint/scale 依次 `lerp/slerp(logicalPose, pt)`，并按 `lastRenderPosePartialTick` 缓存。
- Sable 内实现：`dev.ryanhcode.sable.sublevel.SubLevel implements SubLevelAccess`；服务端 `ServerSubLevel`，客户端 `ClientSubLevel implements ClientSubLevelAccess`。
- **注意**：`renderPose()` 不在 `SubLevelAccess` 上，只在 `ClientSubLevelAccess` 上；服务端只有 `logicalPose()/lastPose()`。

### 1.2 单例入口

```java
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;

SableCompanion helper = SableCompanion.INSTANCE;   // ServiceLoader 装载
```

- `SableCompanion.INSTANCE` 经 `ServiceLoader` 选择实现：Sable 在场时装载 `dev.ryanhcode.sable.ActiveSableCompanion`（优先级默认 1000），Sable 缺席时装载 `DefaultSableCompanion`（`@LoadPriority(500)`，全部为安全空实现）。
- Sable 源码与 Create Aeronautics 内部统一通过 `dev.ryanhcode.sable.Sable.HELPER` 字段引用同一个 `SableCompanion` 实例（CA 代码原文：`Sable.HELPER.projectOutOfSubLevel(level, ...)`）。本 mod 两种写法等价，建议直接用 `SableCompanion.INSTANCE`（可走 companion 库、无 Sable 时安全降级）。

### 1.3 关键方法（签名以源码为准）

```java
// 查"该点所在 plot 的子维度"，无则 null（按 chunk 定位，故同 plot 内点都在）
@Nullable SubLevelAccess getContaining(Level level, double blockX, double blockZ);
@Nullable SubLevelAccess getContaining(Level level, Vector3dc pos);      // 以及 Vec3i/Position/SectionPos/ChunkPos/Entity/BlockEntity 重载
@Nullable SubLevelAccess getContaining(Entity entity);

// 是否位于 plot 网格内（极端坐标的 plot 区域）
boolean isInPlotGrid(Level level, Vector3dc pos);

// 把点从 plot 局部投影到全局（不在子维度内则原样返回）
Vector3d projectOutOfSubLevel(Level level, Vector3dc pos, Vector3d dest);  // 推荐（无分配）
default Vector3d projectOutOfSubLevel(Level level, Vector3d pos);          // 原地
Vec3    projectOutOfSubLevel(Level level, Vec3 pos);                       // @Deprecated（2.0.0 移除）
Vec3    projectOutOfSubLevel(Level level, Position pos);

// 两点全局距离（两端各自 projectOutOfSubLevel 后再算）
double distanceSquaredWithSubLevels(Level level, Vector3dc a, Vector3dc b);
double distanceSquaredWithSubLevels(Level level, double aX, double aY, double aZ,
                                     double bX, double bY, double bZ);
// 另有 rectilinearDistanceWithSubLevels（Chebyshev）

// 实体跟踪关系
@Nullable SubLevelAccess getTrackingSubLevel(Entity entity);
@Nullable SubLevelAccess getTrackingOrVehicleSubLevel(Entity entity);
@Nullable SubLevelAccess getVehicleSubLevel(Entity entity);

// 某点的全局速度（子维度带动）与"相对空气"速度
Vector3d getVelocity(Level level, Vector3dc pos, Vector3d dest);                     // [m/s]
Vector3d getVelocityRelativeToAir(Level level, Vector3dc pos, Vector3d dest);        // [m/s]
```

`ActiveSableCompanion.projectOutOfSubLevel` 的真实实现（决定了语义）：

```java
final SubLevel subLevel = this.getContaining(level, pos);
if (subLevel == null) return dest.set(pos);
final Pose3dc pose = (level instanceof LevelPoseProviderExtension ext)
        ? ext.sable$getPose(subLevel)      // clip_overwrite 场景的位姿覆盖
        : subLevel.logicalPose();
return pose.transformPosition(pos, dest);  // plot 局部 → 全局
```

`distanceSquaredWithSubLevels` 实现为：两端分别 `projectOutOfSubLevel` 后 `distanceSquared`（`ActiveSableCompanion` 源码），因此**永远不要**直接用 `a.distanceToSqr(b)` 比较 plot 内外两点（companion README 明确警告）。

### 1.4 实体在 plot ↔ global 之间的转换

- `dev.ryanhcode.sable.api.entity.EntitySubLevelUtil`：
  - `kickEntity(SubLevel, Entity)` —— 子维度踢人到全局的**权威实现**：位置 `logicalPose().transformPosition(pos)`，速度与视线 `logicalPose().transformNormal(...)`，并叠加子维度获得的线速度（`Sable.HELPER.getVelocity`，m/s → m/t 除以 20）。
  - `setOldPosNoMovement(Entity)` —— 用 `lastPose ∘ logicalPose⁻¹` 计算"看似没动"的旧坐标。
  - `shouldKick(Entity)` —— `#sable:retain_in_sub_level` 标签的实体（盔甲架、画）不踢出。
- `dev.ryanhcode.sable.api.SubLevelHelper`（标注 `@ApiStatus.Internal`，但方法为 public static）：
  - `pushEntityLocal(subLevel, entity)` / `popEntityLocal(...)`：临时把实体（位置 `transformPositionInverse/transformPosition`、朝向与速度 `transformNormalInverse/transformNormal`）压入/弹出 plot 局部坐标，内部用 ThreadLocal 缓存旋转。
- wiki（`wiki/Working with Entities.md`）给出的 `EntitySubLevelUtil.getTrackingSubLevel(entity)` **与当前源码不符**（该类无此方法），应改用 `SableCompanion.getTrackingSubLevel(entity)` —— 见不确定项 U6。

### 1.5 对 M1 的结论：门实体位于子维度内时如何投影

1. **拿位姿**：`SubLevelAccess sl = SableCompanion.INSTANCE.getContaining(level, doorPos)`；`sl == null` 说明门在普通世界，走 ImmPtl 原逻辑。
2. **门两端坐标（全局）**：`global = SableCompanion.INSTANCE.projectOutOfSubLevel(level, localPos, new Vector3d())`（等价于 `sl.logicalPose().transformPosition(local, dest)`）。**优先用 `projectOutOfSubLevel`**，因为它处理了 `LevelPoseProviderExtension` 的位姿覆盖分支，手写 `logicalPose()` 会漏掉。
3. **渲染/相机侧（客户端）**：用 `((ClientSubLevelAccess) sl).renderPose(pt)`（或无参 `renderPose()`）做插值投影，避免视觉抖动；服务端逻辑只用 `logicalPose()`。
4. **距离/范围判断**：一律 `distanceSquaredWithSubLevels`（两端自动投影）。
5. **实体过门**：门内实体被 Sable 视为 plot 内实体；Sable 默认会把它们踢到全局（kickEntity）。若门实体本身挂在子维度结构上（随结构运动），过门传送时应把 ImmPtl 的传送矩阵两端都换算到全局坐标系再计算，随后把目标实体落点再逆变换回目标侧坐标系（目标侧若也在子维度内，用 `logicalPose().transformPositionInverse`）。
6. **位姿含旋转与 scale**：`Pose3d` 暴露 `position()/orientation()/rotationPoint()/scale()`（`ClientSubLevel.renderPose` 证据），投影会带旋转；scale 是否参与 `transformPosition` 未逐行验证 —— 见不确定项 U7。

---

## 2. 气压查询（M3：按 (dimension, y) 查询气压）

### 2.1 运行时查询入口（唯一权威 API）

```java
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;

double pressureAtm = DimensionPhysicsData.getAirPressure(level, globalPosJoml);
// level 决定维度；globalPosJoml.y() 决定高度；返回值单位 ≈ atm（默认海平面 1.0）
```

源码（`DimensionPhysicsData`）：

```java
public static double getAirPressure(final Level level, final Vector3dc pos) {
    final DimensionPhysics physics = of(level);                 // 该维度配置
    final DimensionPhysics defaultPhysics = getDefault(level);  // 缺省回退
    final double pressure = physics.basePressure().orElseGet(defaultPhysics.basePressure()::orElseThrow);
    final BezierResourceFunction curve = physics.pressureFunction().orElseGet(defaultPhysics.pressureFunction()::orElseThrow);
    return pressure * curve.evaluateFunction(pos.y());          // base_pressure × Bezier(y)
}
```

同族静态入口：`getGravity(level[, pos, dest])`、`getMagneticNorth(level)`、`getUniversalDrag(ServerLevel)`。**没有**按 `(ResourceKey<Level>, y)` 的重载 —— 维度信息由 `level` 参数携带，所以调用方手里必须有对应 `Level` 实例。

`DimensionPhysics` record 字段（与任务描述一致，已核对源码）：
`dimension, priority, universalDrag, baseGravity, basePressure, pressureFunction, magneticNorth, ignoreChunks`；默认常量 `DEFAULT_PRESSURE = 1.0`、`DEFAULT_GRAVITY = (0, -11, 0)`、`DEFAULT_UNIVERSAL_DRAG = 0.09`。

### 2.2 数据从哪来（服务端 / 客户端同步链）

- **服务端**：数据包 JSON `/data/<namespace>/dimension_physics/<name>.json`
  → `DimensionPhysicsData.ReloadListener`（`SimpleJsonResourceReloadListener`，name/id = `sable:dimension_physics`）
  → `DimensionPhysics.CODEC.parse` → `addPhysicsWithPriority(dimKey, data)`（**priority 高者胜**；Sable 内置默认 priority=0，数据包默认 1000 自动覆盖）
  → 静态表 `DIMENSION_PHYSICS_DATA: Map<ResourceKey<Level>, DimensionPhysics>`。
- **客户端**：`SableCommonEvents.syncDataPacket(sink)` 内 `sink.sendPacket(DimensionPhysicsData.compilePacket())`
  → `ClientboundDimensionPhysicsPacket(List<DimensionPhysics>)`（Veil TCP 包，payload `sable:dimension_physics`，`DimensionPhysics.STREAM_CODEC` 含 `BezierResourceFunction` 全曲线）
  → `handle()` 在 `Minecraft.execute` 里 `clearPhysics()` 后逐条 `putPhysics(...)`。
- **缺省回退**：`getDefault(level)` 为无配置维度惰性生成 `DimensionPhysics.createDefault(level)`（近似指数衰减曲线：海平面 1.0、地下 clamp ≤1.5、顶部 40m 平滑归零，`baseSlope=-0.004`），并缓存。`getAirPressure` 对 `basePressure`/`pressureFunction` 缺项逐级回退到 default，因此**曲线缺省维度也能查**（M3 的"回退默认曲线"边界情况天然满足）。
- `BezierResourceFunction.evaluateFunction(y)`：按 altitude 找区间做三次 Hermite 插值（输入 altitude/value/slope），低于首节点取首节点值、高于末节点取末节点值，结果 `Math.max(..., 0)`（**NaN/负值不会出现于正常输入，但 y=NaN 时 `position < point.altitude()` 全为 false，会走 `index >= size-1` 分支返回末节点值**——M3 仍应自行做 NaN 防护）。

wiki（`wiki/Dimension Physics Data.md`）给出的内置默认曲线数值与 `createDefault` 代码一致（Overworld 海平面 y=63 处 1.0，y=320 处 0.0 等），可直接用于单测期望值。

### 2.3 查询前必须投影到全局坐标（两侧证据）

Sable 自身升力计算（`BlockSubLevelLiftProvider.sable$contributeLiftAndDrag`）：

```java
final Pose3d pose = subLevel.logicalPose();
final double pressure = DimensionPhysicsData.getAirPressure(
        subLevel.getLevel(), pose.transformPosition(LIFT_POS, TEMP));  // plot 局部 → 全局后查询
```

Create Aeronautics 热气球（`BlockEntityLiftingGasProvider.getAirPressure`）：

```java
default double getAirPressure(final ClientBalloonInfo balloonInfo, final Level level) {
    final Vector3dc globalPosition = Sable.HELPER.projectOutOfSubLevel(level, JOMLConversion.toJOML(balloonInfo.gasCenter()));
    return DimensionPhysicsData.getAirPressure(level, globalPosition);
}
```

**即：点在子维度（plot）内时，先 `projectOutOfSubLevel`（或 `logicalPose().transformPosition`）再查气压**，否则读到的是 plot 里的极端坐标 Y，曲线取值完全错误。这正是 M3 采样门两侧位置的既定做法：

```java
// M3 模板：门两侧 ΔP（两侧各自维度 + 投影后的全局 Y）
Vec3 sideA = ...; // 门 A 侧采样点（可能是 plot 局部坐标）
Vec3 sideB = ...;
double pA = DimensionPhysicsData.getAirPressure(levelA,
        SableCompanion.INSTANCE.projectOutOfSubLevel(levelA, JOMLConversion.toJOML(sideA), new Vector3d()));
double pB = DimensionPhysicsData.getAirPressure(levelB,
        SableCompanion.INSTANCE.projectOutOfSubLevel(levelB, JOMLConversion.toJOML(sideB), new Vector3d()));
double dP = pA - pB;   // atm；|dP| < ε(0.005) 时视为 0
```

服务端与客户端调用**完全相同**（同一个静态类、同一份 `DIMENSION_PHYSICS_DATA`，客户端由同步包填充），无需区分 side；唯一前提是客户端已收到 `ClientboundDimensionPhysicsPacket`（登录/数据重载时经 `syncDataPacket` 发出）。

### 2.4 Create Aeronautics 是否另有封装？

**结论：没有独立的气压查询封装层。** CA（`dev.eriksonn.aeronautics` 包）全模块树中与气压相关的只有：
- `BlockEntityLiftingGasProvider.getAirPressure(...)` —— 上述两行组合（`projectOutOfSubLevel` + `DimensionPhysicsData.getAirPressure`），气球 tooltip 的升力 `lift = clientBalloonLift * airPressure`；
- `content/ponder/scenes/AirPressureScenes.java` —— Ponder 演示场景；
- `config/server/AeroPhysics.java` —— CA 自身物理配置类（本次未读内容，未见证据表明它封装气压曲线）。

因此我们直接依赖 `DimensionPhysicsData` 即可，与 CA 不产生分叉。（旁证：mcmod 气压条目也说明气压由 Sable 的分段函数给出。）

---

## 3. 受力入口（M3：对子维度结构施加点力 + 力矩）

### 3.1 ForceTotal / ForceGroups / QueuedForceGroup 的生命周期

包：`dev.ryanhcode.sable.api.physics.force`

- `ForceGroup` —— record `(Component name, Component description, int color, boolean defaultDisplayed)`，仅是"力的分类"（用于 GUI 展示与分组）。
- `ForceGroups` —— 注册表 `sable:force_groups`（Veil `RegistrationProvider`）。内置：`GRAVITY / DRAG / LEVITATION / BALLOON_LIFT / PROPULSION / LIFT / MAGNETIC_FORCE`。
- `ForceTotal` —— 累加器，内部 `localForce/localTorque`（plot 局部坐标系）：
  - `applyImpulseAtPoint(MassData mass, Vector3dc position, Vector3dc force)`：
    `localForce += force;  localTorque += (position − mass.getCenterOfMass()) × force;`
    —— `position` 即 **plot 局部坐标**（javadoc："the position inside the plot"），力矩由质心叉积自动产生，**这就是"点力+力矩"的入口**。
  - 重载：`applyImpulseAtPoint(ServerSubLevel, ...)`（内部取 `getMassTracker()`）、`applyImpulseAtPoint(MassTracker, Vec3, Vec3)`。
  - `@ApiStatus.Internal applyForces(RigidBodyHandle)`：与上次比较变化 >1e-5 才 `wakeUp`，然后 `handle.applyLinearAndAngularImpulse(localForce, localTorque, wakeUp)` 并清零。
- `QueuedForceGroup` —— 绑定一个 `ServerSubLevel` 的力分组：
  - `applyAndRecordPointForce(Vector3dc point, Vector3dc force)` → `forceTotal.applyImpulseAtPoint(subLevel.getMassTracker(), point, force)` +（可选）记录单点力用于 GUI（`isTrackingIndividualQueuedForces()` 开启时，|force|>1e-3 才记）；
  - `getForceTotal()`、`reset()`。
- `ServerSubLevel`：
  - `getOrCreateQueuedForceGroup(ForceGroup)` → 惰性 `Object2ObjectMap<ForceGroup, QueuedForceGroup>`；
  - `prePhysicsTickBegin()` —— 每个 substep 开头 `reset()` 全部分组；
  - `applyQueuedForces(...)` —— 每个 substep 把各分组 `handle.applyForcesAndReset(group.getForceTotal())`。

### 3.2 完整时序（`SubLevelPhysicsSystem.tickPipelinePhysics`，每个 physics substep）

```
substep (dt = 1/20/substepsPerTick):
  1) 每个 ServerSubLevel.prePhysicsTickBegin()          → QueuedForceGroup.reset()
  2) updateMergedMassData()
  3) ServerSubLevel.prePhysicsTick(...)                 → Sable 内部 lift/drag/浮空块/反应轮贡献
  4) SableEventPublishPlatform.prePhysicsTick(sys, dt)
        └─ NeoForge.EVENT_BUS.post(ForgeSablePrePhysicsTickEvent)   ★ 外部 mod 施力窗口
  5) 每个 ServerSubLevel.applyQueuedForces(...)         → ForceTotal → RigidBodyHandle 脉冲（本 substep 生效）
  6) IN_PHYSICS_STEP = true; pipeline.physicsTick(dt); IN_PHYSICS_STEP = false
  7) NeoForge.EVENT_BUS.post(ForgeSablePostPhysicsTickEvent)        → ForgeSablePostPhysicsTickEvent
```

要点：
- 事件**每个 game tick 触发多次**（`substepsPerTick` 次），分组在每次 substep 开头被 reset —— 施力逻辑必须按 substep 幂等地重新计算（这正是"影响物理世界的逻辑放 physics tick 而非 game tick"的原因，事件 javadoc 原话）。
- 事件回调拿到的 `physicsSystem` 即该 `ServerLevel` 的系统：`sys.getLevel()`、`sys.getPhysicsHandle(subLevel)`、`sys.queryIntersecting(bounds)`。
- 施力在步骤 5 被消费，**同一个 substep 内即生效**。

### 3.3 事件订阅的确切类名（NeoForge）

- 总线发布实现：`dev.ryanhcode.sable.neoforge.platform.SableEventPublishPlatformImpl`
  → `NeoForge.EVENT_BUS.post(new ForgeSablePrePhysicsTickEvent(physicsSystem, timeStep))`。
- 事件类：`dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent extends net.neoforged.bus.api.Event`
  访问器：`getPhysicsSystem()`、`getTimeStep()`。
  配套：`ForgeSablePostPhysicsTickEvent`、`ForgeSableSubLevelContainerReadyEvent`。
- common 层接口 `dev.ryanhcode.sable.api.event.SablePrePhysicsTickEvent` / `SablePostPhysicsTickEvent` 是**平台内部发布接口，不直接挂总线**，外部 mod 订阅请用 `Forge*` 类。

### 3.4 可直接编码的调用模板

```java
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.neoforged.bus.api.SubscribeEvent;
import org.joml.Vector3d;

public final class WindForceApplier {

    @SubscribeEvent
    public static void onPrePhysicsTick(final ForgeSablePrePhysicsTickEvent event) {
        final SubLevelPhysicsSystem sys = event.getPhysicsSystem();
        final double dt = event.getTimeStep();                       // 1/20/substepsPerTick

        final SubLevelContainer container = SubLevelContainer.getContainer(sys.getLevel());
        if (container == null) return;

        for (final SubLevel raw : container.getAllSubLevels()) {
            if (!(raw instanceof final ServerSubLevel sub) || sub.isRemoved()) continue;

            // ---- ① 计算门对结构的风力（全局坐标系，N）----
            final Vector3d globalForce = computeWindForceOnDoor(sub);   // 业务逻辑，返回 [N]
            final Vector3d globalPoint = computeDoorCenterGlobal(sub);  // 门中心（全局坐标）

            // ---- ② 全局 → plot 局部（position 与 force 都要转！）----
            final Vector3d localPoint = sub.logicalPose()
                    .transformPositionInverse(globalPoint, new Vector3d());
            final Vector3d localForce = sub.logicalPose()
                    .transformNormalInverse(globalForce, new Vector3d())
                    .mul(dt);                                          // 见不确定项 U1（单位）

            // ---- ③ 经 QueuedForceGroup 施加"点力+力矩"（同 substep 生效）----
            sub.getOrCreateQueuedForceGroup(ForceGroups.LIFT.get())    // 先复用内置组，见 U2
               .applyAndRecordPointForce(localPoint, localForce);
        }
    }
}
```

等价的**立即式**入口（绕过 QueuedForceGroup，同样在事件里调用）：

```java
dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle handle =
        sys.getPhysicsHandle(subLevel);                 // 或 RigidBodyHandle.of(subLevel)
handle.applyImpulseAtPoint(localPoint, localForce);     // point/force 均为 plot 局部
handle.applyLinearAndAngularImpulse(localImpulse, localTorque);  // 已知力矩时直接给
```

`RigidBodyHandle` 其它可用方法：`getLinearVelocity(dest)`、`getAngularVelocity(dest)`、`addLinearAndAngularVelocity(...)`、`teleport(pos, orientation)`、`isValid()`、`applyForcesAndReset(ForceTotal)`。

**坐标系规则（关键）**：`applyImpulseAtPoint` 的 `position` 是 plot 局部坐标（力矩 = (point − 质心) × force），`force` 也是局部坐标系下的量（Sable 内部 `BlockSubLevelLiftProvider` 先 `pose.transformNormalInverse(velocity)` 再 `recordPointForce(LIFT_POS 局部, LIFT_FORCE 局部)`）。全局量必须先 `transformPositionInverse` / `transformNormalInverse`。

**作用域提醒**：只有位于某个子维度 plot 内的结构才有 Sable 刚体可施力；门若在普通世界（`getContaining == null`），Sable 没有对应受力对象，M3 需走 ImmPtl/原版侧逻辑（或忽略结构受力）。

### 3.5 与风系统（M3）相关的额外发现

- `dev.ryanhcode.sable.api.SubLevelHelper.registerWindProvider(BiFunction<Vector3dc, Level, Vector3dc>)`：Sable 预留的**风速提供者**注册点；`getVelocityRelativeToAir(level, pos, dest)` = `Sable.HELPER.getVelocity(level, pos, dest)` 减去所有注册风provider 的风速（`velocity.sub(airVelocity)`）。M3 的"门间风"理论上也可以注册为一个 wind provider，让 CA 的气动计算直接感受到我们的风 —— 但该类标注 `@ApiStatus.Internal`，是否长期可用见不确定项 U8。

---

## 4. 不确定项清单

| # | 不确定项 | 现状与建议 |
|---|---------|-----------|
| U1 | **力的单位**：`ForceTotal` javadoc 写 `[N]/[Nm]`，但按 substep 施加；Sable 内部 `BlockSubLevelLiftProvider` 计算力时乘了 `timeStep`，说明 pipeline 实际按**每 substep 脉冲（N·s）**消费 | 模板按 Sable 内部做法乘 `dt`；M1/M3 冒烟时用已知质量结构验证 Δv = J/m，实测确认后固定系数 |
| U2 | 第三方 mod 向 `sable:force_groups` 注册**自定义 ForceGroup** 的确切方式（Veil `RegistrationProvider.get(key, modid)` 跨 mod 使用、注册时序）未验证 | 先复用内置组（`ForceGroups.LIFT/PROPULSION/DRAG`），仅影响 GUI 展示分组，不影响物理 |
| U3 | `ForgeSablePrePhysicsTickEvent` 是 **neoforge 平台类**；Fabric 平台的发布实现本次未查 | 本项目目标 NeoForge 1.21.1，可用；跨平台再查 `fabric/` 模块对应类 |
| U4 | `syncDataPacket`（发送 `ClientboundDimensionPhysicsPacket`）的触发时机只确认到"由 `SableCommonEvents.syncDataPacket` 统一发送"，未逐行确认登录/`/reload` 的具体挂点 | 客户端查询气压前若需强一致，可在首次收到包前回退 `getDefault`（语义已安全） |
| U5 | `projectOutOfSubLevel` 内的 `LevelPoseProviderExtension.sable$getPose(subLevel)` 分支（Sable `mixin/clip_overwrite` 相关）未深挖其激活条件 | 统一走 `SableCompanion.projectOutOfSubLevel` 即自动覆盖两种分支；勿手写 `logicalPose()` |
| U6 | wiki `Working with Entities.md` 的 `EntitySubLevelUtil.getTrackingSubLevel(entity)` 与当前源码不符（该类无此方法） | 用 `SableCompanion.getTrackingSubLevel(entity)`（@since 1.5.0）；wiki 可能滞后 |
| U7 | `Pose3d` 的 `scale()` 是否参与 `transformPosition` 未逐行验证（`renderPose` 确认会 lerp scale） | M1 若出现缩放门投影偏差，优先检查此处；ImmPtl 侧 transform 是否支持非均匀 scale 也需 M1 单独验证 |
| U8 | `SubLevelHelper.registerWindProvider` 标注 `@ApiStatus.Internal`，Sable 版本升级可能移除 | 可作为 M3 增强项（让 CA 气动感知我们的风），不作为主路径依赖 |
| U9 | CA `config/server/AeroPhysics.java` 内容未读；"CA 无独立气压封装"结论基于全模块文件名扫描 + 热气球调用点原文 | 若后续需要，可补读该文件确认其配置项与气压曲线无关 |
| U10 | `getVelocity(level, pos, dest)` 对"点不在任何子维度"时返回 `dest.zero()`（不是实体真实速度）；M3 计算相对风速时语义要区分 | 结构受力只在子维度内施加，此差异不影响主路径 |

---

## 5. 证据索引（源码路径 → 结论）

| 结论 | 源码 |
|------|------|
| SubLevelAccess / renderPose 定义 | `sable-companion/common/src/main/java/dev/ryanhcode/sable/companion/SubLevelAccess.java`、`ClientSubLevelAccess.java` |
| projectOutOfSubLevel / distanceSquared 真实实现 | `sable/.../ActiveSableCompanion.java`（`getContaining`→`logicalPose().transformPosition`；距离两端各投影） |
| companion README 用法与警告 | `cdn.jsdmirror.com/gh/ryanhcode/sable-companion@main/README.md` |
| getAirPressure / 回退 / 注册表 | `sable/.../physics/config/dimension_physics/DimensionPhysicsData.java`、`DimensionPhysics.java`、`BezierResourceFunction.java` |
| 客户端同步 | `sable/.../network/packets/tcp/ClientboundDimensionPhysicsPacket.java`、`SableCommonEvents.syncDataPacket` |
| 默认曲线与 datapack 格式 | `sable/wiki/Dimension Physics Data.md`、`DimensionPhysics.createDefault` |
| 气压查询前投影（Sable 侧） | `sable/.../api/block/BlockSubLevelLiftProvider.java` |
| 气压查询前投影（CA 侧） | `Simulated-Project/aeronautics/.../content/blocks/hot_air/BlockEntityLiftingGasProvider.java` |
| 物理 substep 时序 | `sable/.../sublevel/system/SubLevelPhysicsSystem.java#tickPipelinePhysics` |
| QueuedForceGroup 生命周期 | `sable/.../sublevel/ServerSubLevel.java`（`prePhysicsTickBegin`/`applyQueuedForces`/`getOrCreateQueuedForceGroup`） |
| 点力+力矩 | `sable/.../api/physics/force/ForceTotal.java#applyImpulseAtPoint`、`QueuedForceGroup.java` |
| NeoForge 事件发布 | `sable/neoforge/.../platform/SableEventPublishPlatformImpl.java`、`event/ForgeSablePrePhysicsTickEvent.java` |
| 风 provider 注册点 | `sable/.../api/SubLevelHelper.java#registerWindProvider / getVelocityRelativeToAir` |
| 实体 plot↔global | `sable/.../api/entity/EntitySubLevelUtil.java#kickEntity`、`api/SubLevelHelper.java#pushEntityLocal/popEntityLocal` |
