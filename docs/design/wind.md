# 风系统设计文档（M3 实现前规格）

- 状态：草案（待 lead 评审）
- 日期：2026-12-26
- 作者：wind-spec（task-3）
- 依赖文档：
  - [`spike-s1-render-context.md`](spike-s1-render-context.md)（ImmPtl × Sable 渲染上下文，R-E 位姿投影风险）
  - `docs/design/spike-s2-sable-api.md`（Sable 气压查询 / 受力入口 / 位姿投影——**撰写本文时 task-2 尚未完成，相关内容标 TBD**）
  - ADR-0001（ImmPtl Neo 6.0.7 基线）、ADR-0003（不引用 immersiveportals-x-sable）
- 单位约定（全文适用）：世界 1 格 = 1 m（Sable 默认重力 −11 m/s² 佐证该约定）；
  时间步长 Δt = 1/20 s（服务端每 tick 施加一次力，不按真实时间缩放）；
  气压 P 的单位按 **atm** 解读（Sable `DimensionPhysics.DEFAULT_PRESSURE = 1.0`，
  海平面 ≈ 1.0、地下封顶 1.5，为标准大气压的倍数），换算 1 atm = 101325 Pa
  ——**该单位解读标 TBD，由 spike-s2 确认**。

---

## 1. 物理模型

### 1.1 伯努利推导与风速公式

门两侧取静压 P₁、P₂（采样方式见 §2），压差：

```
ΔP = P₁ − P₂                                    [atm]
ΔP_Pa = ΔP × 101325                             [Pa]
```

伯努利方程沿流线（不可压缩、定常、忽略位能差，两侧滞止压力即 P₁、P₂）：

```
P₁ + ½ρ·0² = P₂ + ½ρ·v²   ⇒   |v| = √(2·|ΔP_Pa| / ρ)
```

引入游戏化系数 k 与符号（方向见 §1.2），最终风速标量：

```
v = sgn(ΔP) · k · √( 2·|ΔP|·101325 / ρ )                 （公式 1）
```

| 符号 | 含义 | 默认值 |
|---|---|---|
| ρ | 空气密度 | **1.225 kg/m³**（配置 `wind.rho`） |
| k | 可配置游戏化系数（压低真实风速，避免 1 atm ≈ 400 m/s 的荒谬值） | **0.35**（配置 `wind.k`） |
| sgn(ΔP) | 符号决定流向（§1.2） | — |

取值示例（k=0.35、ρ=1.225）：

| ΔP (atm) | \|v\| (m/s) |
|---|---|
| 0.005（= ε，临界） | 10.06 |
| 0.01 | 14.23 |
| −0.01 | −14.23（方向相反） |
| 1.0 | 142.32（被 `wind.maxWindSpeed` 截断，见 §6） |

实现要求：`|ΔP| < ε`（ε 默认 **0.005 atm**，配置 `wind.pressureEpsilon`）时视为
ΔP = 0，v = 0，系统静默（§7.1）；所有中间量做 `Double.isFinite` 校验（§7.3）。

### 1.2 方向定义（高压侧吸、低压侧吹，穿过门洞）

设门对 A ↔ B（A 为源门实体所在侧，B 为 `dimensionTo` 目的地侧），
两侧外法线 n̂_A、n̂_B 分别指向各自维度中**背离门洞**的方向（A 侧即
`Portal.getNormal()`，B 侧用关联目标门实体的 `getNormal()`，无目标门实体时由
destination 旋转推导——推导细节 TBD，见 §9）。

- **ΔP > 0（P_A 更高）**：气流从 A 侧穿过门洞流向 B 侧。
  - A 侧（高压侧）：**吸**，区域速度方向 = **−n̂_A**（指向门洞）；
  - B 侧（低压侧）：**吹**，区域速度方向 = **+n̂_B**（背离门洞）。
- **ΔP < 0**：方向整体反转（A 侧吹、B 侧吸）。
- **ΔP = 0**：无流动。

即流动方向恒为「从高压侧经门洞指向低压侧」；实现中只需一个布尔
`flowAtoB = (ΔP > 0)` 即可导出两侧方向（同步包 `flags` bit1，见 §4）。

### 1.3 实体阻力 → 加速度的离散化

实体在区域内的**相对风速**（矢量）：

```
v_rel = û_field · V(t) − v_entity                （公式 2）
```

其中 `û_field` 为该点场方向（§1.2），`V(t)` 为该点风速大小（§3），
`v_entity` 为实体当前速度（`Entity.getDeltaMovement()`）。

阻力（矢量形式，方向沿 v_rel）：

```
F = ½ · ρ · Cd · A_proj · |v_rel| · v_rel         （公式 3）
```

- Cd = **1.0**（配置 `wind.dragCoefficient`）。
- A_proj 为实体碰撞箱在垂直于流向平面上的投影面积。对轴对齐碰撞箱
  (w×h×d) 与单位流向 û：

```
A_proj = |û_x|·(h·d) + |û_y|·(w·d) + |û_z|·(w·h)   （公式 4）
```

  例：玩家 0.6×1.8×0.6，水平横吹（û 沿 x）→ A_proj = 1.8×0.6 = **1.08 m²**；
  竖直下吹（û 沿 y）→ A_proj = 0.6×0.6 = **0.36 m²**。
- 转加速度与逐 tick 离散化：

```
a = F / m                                          （公式 5）
Δv_tick = clamp(a, maxAccel) · Δt,   Δt = 1/20 s   （公式 6）
v_entity' = v_entity + Δv_tick
```

  实体质量 m = 配置 `wind.entityMass`（默认 **60 kg**，全实体统一；
  按实体类型覆盖表留作扩展点）。加速度模长被 `wind.maxAcceleration`
  （默认 20 m/s²）截断，防止极端 ΔP 把实体打飞。

  数值例：V=10 m/s、A_proj=1 m²、Cd=1 → F = 0.5×1.225×1×100 = **61.25 N**；
  m=60 → a = **1.0208 m/s²**；每 tick Δv = **0.05104 m/s**（约 1 s 累积 1 m/s）。

- 施力范围仅限 §3 的两侧区域；旁观者跳过；乘骑实体只对其**载具**施加，
  避免叠加（§7.9）。实体被推出门平面后由 ImmPtl 传送机制自动完成跨门
  （本模块不做传送），跨门后进入对侧区域、受反向的"吹"侧继续作用（§7.13）。

### 1.4 结构受力（applyImpulseAtPoint 点力 + 力矩）

当门附着于 Sable 子维度结构时，风对结构施加刚体力：

```
A_door = w · h                    （门矩形世界单位面积，含缩放，§7.4）
F_s = ½ · ρ · Cd · A_door · V₀² · structureForceScale      （公式 7）
J   = F_s · Δt_physics            （线冲量，Δt_physics 默认 1/20 s，TBD 见 §9）
τ   = r × F_s                     （力矩，r = 施力点 − 结构质心）
```

- 施力点：**门洞中心在子维度 plot 局部坐标系中的位置**（随结构位姿实时投影，
  不是全局坐标）——经 `ForceTotal.applyImpulseAtPoint(J, point)` 施加，
  该接口一步同时产生线冲量与角冲量（τ 自动由 r×J 得出）。
- 力方向 = 门洞处场方向（§1.2，取 t=0 处）。
- 仅在门附着于子维度时执行；普通方块门只做实体阻力，不做结构受力。
- 具体调用时机（`SablePrePhysicsTickEvent`？）、`ForceTotal` 获取路径、
  局部坐标系原点约定：**TBD，依赖 spike-s2 的"受力入口"结论**（§9）。

---

## 2. ΔP 采样

### 2.1 采样点

对门对的每一侧 i ∈ {A, B}，取**真实世界位置**（而非门实体名义坐标）：

```
C_i = 侧 i 门洞中心的世界坐标
     （若门附着于子维度：C_i = Sable 位姿变换后的投影坐标，随结构每 tick 更新）
n̂_i = 侧 i 外法线
S_i = C_i + n̂_i · sampleOffset                    （公式 8）
```

- `sampleOffset`（配置，默认 0.5 m）：把采样点推出门面，避免正好落在界面奇点；
  门平面倾斜时该偏移也会改变采样 Y，必须按法线投影计算（不能只取 C_i.y）。
- 维度：`dim_i` = 侧 i 所在维度（A = 门实体所在维度，B = `Portal.dimensionTo`）。

### 2.2 气压查询

```
P_i = basePressure(dim_i) × bezier_{dim_i}(S_i.y)          （公式 9）
ΔP  = P_A − P_B                                             （公式 10）
```

已确认的 Sable 事实（源码：`physics/config/dimension_physics/`，经镜像抓取）：

- `record DimensionPhysics(ResourceLocation dimension, int priority,
  Optional<Float> universalDrag, Optional<Vector3f> baseGravity,
  Optional<Double> basePressure, Optional<BezierResourceFunction> pressureFunction,
  Optional<Vector3f> magneticNorth, boolean ignoreChunks)`；
  `DEFAULT_PRESSURE = 1.0`。
- `BezierResourceFunction.evaluateFunction(y)`：分段三次 Hermite/Bezier，
  端点外取端值、结果 `max(…, 0)`；**空点集返回 1.0**；
  单点集返回该点值。`createDefault(Level)` 构造以海平面为中心的指数衰减曲线
  （斜率 −0.004、地下封顶 1.5、建造高度上限前 40 m 平滑归零）。

**运行时查询入口（如何从 (dimension, y) 拿到 DimensionPhysics）——TBD**：
待 spike-s2 给出注册表/网络同步（`ClientboundDimensionPhysicsPacket`）的确切
读取路径；在此之前本文按"存在服务端 `DimensionPhysics` 查询 API + 客户端
已同步同名数据"的假设设计，接口签名见 §9。

### 2.3 判定

- `|ΔP| < ε`（ε = `wind.pressureEpsilon`，默认 **0.005 atm**）→ 风静默（§7.1）。
- ε 使用**严格小于**；`|ΔP| = ε` 恰好激活（单测覆盖，§8）。

---

## 3. 作用域几何（两侧锥形区）

### 3.1 数学定义

门局部框架：原点 = 门洞中心 C_i，基向量 n̂_i（外法线）、û（宽轴，`axisW`）、
v̂（高轴，`axisH`）。侧 i 的作用域：

```
R_i = { p : p = C_i + n̂_i·t + û·x + v̂·y,
            0 ≤ t ≤ L,
            |x| ≤ w(t)/2,  |y| ≤ h(t)/2 }              （公式 11）

w(t) = w · (1 + β·t/L)      h(t) = h · (1 + β·t/L)     （公式 12）
L    = min(wind.regionMaxLength, max(w, h))             （公式 13）
```

- w、h：门矩形**世界单位**尺寸（含缩放，§7.4）。
- L：长度 ≈ min(8, 门尺寸)——"门尺寸"取门矩形**较长边**，再受
  `wind.regionMaxLength`（默认 8）封顶；结果再夹到 [1, 32]。
- β = `wind.regionTaper`（默认 **0.25**）：t=0 处截面恰为门矩形（§任务要求
  "截面=门矩形"即指 mouth 处），沿 t 线性外扩成锥台；β=0 退化为直柱。
- 两侧区域分别位于各自维度：R_A ⊂ dim_A，R_B ⊂ dim_B。

### 3.2 区内风速分布

由流量连续（截面积 ∝ (1+βt/L)²）+ 出口线性衰减：

```
V(t) = V₀ · (1 − t/L)^γ / (1 + β·t/L)²          （公式 14）
```

- V₀ = |公式 1| 的结果（门口风速，m/s）；γ = `wind.velocityFalloff`（默认 1.0）。
- t = 0 处 V = V₀；t = L 处 V = 0（边界半开，§7.13）。
- 方向：§1.2（整侧恒定，不随 t 变）。

### 3.3 实体遍历（AABB 查询）

每 `wind.entityScanInterval` tick（默认 1）对每个激活门执行：

1. 由 R_i 的 8 个锥台顶点（t=0 的 4 个 + t=L 处按 w(L)/h(L) 缩放的 4 个）
   求**保守世界 AABB**（门任意旋转均成立）。
2. `level.getEntities(null, aabb, e -> e.isAlive() && !e.isSpectator())`
   得候选集（AABB 查询，O(候选) 而非全量遍历）。
3. 对每个候选取碰撞箱中心，用点积换算局部坐标 (t, x, y)：
   `t = (p−C_i)·n̂_i` 等，按公式 11 判定是否在区域内
   （AABB 只是粗筛，最终以精确判定为准）。
4. 在区域内按公式 14 取 V(t)、§1.2 取方向，进入公式 2–6 施力。

服务端权威执行；客户端不遍历实体、不施力。

---

## 4. 同步（服务端权威 + S2C 风状态包）

### 4.1 原则

- ΔP、V₀、方向、激活与否**全部由服务端计算**（气压与位姿都是服务端事实）。
- 客户端只消费状态用于粒子/音效（§5），不做实体力的客户端预测。
- 自定义包走 NeoForge payload（play 阶段），协议版本号随包体携带。

### 4.2 包字段设计（`wind_state_s2c`）

| 字段 | 类型 | 说明 |
|---|---|---|
| `portalEntityId` | varint | 源门（A 侧）实体 id；对侧经 ImmPtl 门对关联在客户端推导 |
| `flags` | unsigned byte | bit0 = active；bit1 = `flowAtoB`（ΔP>0 为 1）；bit2–7 保留置 0 |
| `v0` | float | 门口风速模长 V₀（m/s，≥0；方向由 bit1 决定） |
| `deltaP` | float | 带符号 ΔP（atm），供调试 UI/音效微调 |
| `serverTick` | varint | 服务端 game time，用于丢弃乱序旧包 |

门的 w/h/法线/destination 不进包：客户端从 ImmPtl 门实体同步数据推导（§9），
避免重复同步；缩放变化由 ImmPtl 自身同步触发客户端重算区域。

### 4.3 发送策略

- **变化即发**：`active` 翻转、方向翻转、`|V₀ 新 − V₀ 旧| ≥ wind.syncVelocityEpsilon`
  （默认 0.05 m/s）、`|ΔP 新 − ΔP 旧| ≥ ε` 中任一满足 → 立即发包。
- **心跳**：激活状态下每 `wind.heartbeatInterval` tick（默认 **20 tick = 1 Hz**）
  补发一次，抗丢包/抗乱序。
- **停发即静默**：门变为 inactive 时发**最后一个** active=0 的包，之后不再发，
  客户端据此停粒子/音效。
- 客户端收到包：按 `serverTick` 丢弃旧包；门实体移除/卸载时清空本地状态（§7.5）。

---

## 5. 粒子 / 音效（纯客户端表现层）

### 5.1 粒子

- 生成速率（每秒）：

```
N = clamp( round( particleRate · V̄ / particleRefSpeed ), 0, particleRateCap )   （公式 15）
```

  - `particleRate` 默认 **12 个/秒**（V̄ = `particleRefSpeed` = 5 m/s 时恰为默认值）；
  - `particleRateCap` 默认 48 个/秒（全局上限，防爆量）；
  - V̄ 取门口 V₀（表现层无需逐点采样）。
- 粒子速度 **∝ 风速**：`speed = V₀ × particleSpeedScale`（默认 1.0），方向 = 区域场方向
  + ±10% 随机抖动；寿命 `particleLifetime`（默认 40 tick = 2 s）。
- 出生点：两侧区域 mouth 附近随机点（t ∈ [0, 0.2L]，截面内均匀）；
  每侧按各自维度的粒子系统生成（跨维度门两侧各自独立）。
- 玩家距离 > `wind.soundRange` 时不生成（与音效共用监听距离，§6）。

### 5.2 音效

- 循环风声（ambient loop），emitter 置于门洞中心（客户端）。
- **音量 ∝ 风速**：

```
volume = soundMaxVolume · clamp( V₀ / soundFullSpeed, 0, 1 )     （公式 16）
```

  `soundFullSpeed` 默认 15 m/s（达到即满音量），`soundMaxVolume` 默认 0.6。
- 距离 > `soundRange`（默认 24 格）不播放；inactive 或状态包清除 → 立即停声。
- 音高固定 1.0（不随风速变，避免"吸气感"；留配置扩展点但不在本期清单内）。

---

## 6. 配置项清单（共 25 项）

载体：NeoForge `ModConfigSpec`，建议文件 `config/wbw-sable-portal.toml` 的
`wind` 段（实现期可调整，不影响键名）。解析失败/越界 → 回退默认值并 WARN 一次。

| # | 键名 | 默认值 | 范围 | 说明 |
|---|---|---|---|---|
| 1 | `wind.enabled` | true | bool | 总开关 |
| 2 | `wind.rho` | 1.225 | [0.1, 5.0] | 空气密度 kg/m³ |
| 3 | `wind.k` | 0.35 | [0, 1] | 伯努利游戏化系数 |
| 4 | `wind.pressureEpsilon` | 0.005 | [0, 0.1] | ΔP 静默阈值 atm |
| 5 | `wind.dragCoefficient` | 1.0 | [0, 3] | 实体阻力 Cd |
| 6 | `wind.sampleOffset` | 0.5 | [0.1, 8] | 采样点推出门面距离（格） |
| 7 | `wind.regionMaxLength` | 8.0 | [1, 32] | 区域长度上限（格） |
| 8 | `wind.regionTaper` | 0.25 | [0, 1] | 锥度 β |
| 9 | `wind.velocityFalloff` | 1.0 | [0, 2] | 速度衰减指数 γ |
| 10 | `wind.maxWindSpeed` | 50.0 | [0, 200] | V₀ 截断（m/s） |
| 11 | `wind.entityMass` | 60.0 | [1, 1000] | 实体等效质量 kg |
| 12 | `wind.maxAcceleration` | 20.0 | [0, 100] | 单实体加速度上限 m/s² |
| 13 | `wind.structureForceScale` | 1.0 | [0, 10] | 结构受力缩放 |
| 14 | `wind.entityScanInterval` | 1 | [1, 10] | 实体扫描间隔 tick |
| 15 | `wind.syncVelocityEpsilon` | 0.05 | [0, 1] | V₀ 变化发包阈值 m/s |
| 16 | `wind.heartbeatInterval` | 20 | [1, 200] | 心跳间隔 tick（20 = 1 Hz） |
| 17 | `wind.particleRate` | 12 | [0, 64] | 参考风速下粒子数/秒 |
| 18 | `wind.particleRefSpeed` | 5.0 | [0.1, 100] | 粒子速率参考风速 m/s |
| 19 | `wind.particleRateCap` | 48 | [0, 256] | 粒子数/秒上限 |
| 20 | `wind.particleSpeedScale` | 1.0 | [0, 2] | 粒子速度 ∝ V₀ 的比例 |
| 21 | `wind.particleLifetime` | 40 | [1, 200] | 粒子寿命 tick |
| 22 | `wind.soundFullSpeed` | 15.0 | [0.1, 200] | 满音量所需风速 m/s |
| 23 | `wind.soundMaxVolume` | 0.6 | [0, 1] | 最大音量 |
| 24 | `wind.soundRange` | 24 | [0, 64] | 粒子/音效监听距离（格） |
| 25 | `wind.debugLogging` | false | bool | 采样/受力调试日志 |

---

## 7. 边界情况清单

| # | 情形 | 处理 |
|---|---|---|
| 7.1 | **ΔP = 0 / \|ΔP\| < ε** | 静默：不施力、不生成粒子/音效；若此前激活过，发一个 active=0 的状态包后停发 |
| 7.2 | **维度缺省气压曲线** | 该维度无 `DimensionPhysics` 记录 → 用 `basePressure` 默认 1.0；`pressureFunction` 为空 → `evaluateFunction` 返回 1.0（Sable 源码确认）；两侧回退后 ΔP=0 → 静默。完全无记录时可退 `createDefault(level)` 等价曲线（TBD 于 spike-s2 确认注册表语义） |
| 7.3 | **NaN / Inf 防护** | 公式 1/2/3/14 的输入输出全部 `isFinite` 校验；任一非法 → 本 tick 跳过该门，WARN 限频（每门 1 次/分钟）；最终 V₀ 夹到 [0, maxWindSpeed]；配置解析 NaN → 回退默认 |
| 7.4 | **缩放门** | w、h 一律取**世界单位实际尺寸**（含 `Portal.scaling`；若 `width/height` 字段未含缩放则乘 `getScale()`——以渲染尺寸为准，实现期校验）。`A_door = w·h`、区域、A_proj 全部按世界单位；缩放只改面积/区域，不改公式 1。缩放后 w≤0 或非有限 → 该门禁用风 |
| 7.5 | **门卸载 / 禁用** | 激活条件 = 门实体存在 ∧所在维度已加载 ∧ `wind.enabled` ∧ 门未被禁用。条件失效 → 发 active=0 包、清客户端状态、停粒子音效；服务端停止扫描 |
| 7.6 | **跨维度门** | 两侧各按自身 (dim_i, y_i) 查气压（§2）；状态包只带 ΔP 标量，客户端无需目标维度的气压数据；目标维度未加载时气压仍可查（维度属性，不依赖区块），但 destination 若依赖未加载的目标门实体 → 回退 `Portal.destination` 字段（§9） |
| 7.7 | **门随子维度移动** | 采样点 S_i 与区域 R_i 每 tick 用最新位姿投影重算（spike-s1 R-E）；位姿投影失败 → 沿用上一 tick 结果，连续 20 tick 失败 → 本 tick 静默并 WARN |
| 7.8 | **两侧同 (dim, y)** | 同维同高门对（如平开门镜像）→ ΔP ≡ 0 → 永久静默（正常情况，非错误） |
| 7.9 | **乘骑 / 容器实体** | 只对载具（root vehicle）施力，乘客跳过，避免 N 次叠加；活体/玩家/掉落物一视同仁，旁观者跳过；创造模式玩家默认仍受力（可后续加配置） |
| 7.10 | **极端 ΔP** | 公式 1 结果被 `maxWindSpeed` 截断；结构受力（公式 7）同样用截断后的 V₀ |
| 7.11 | **服务端 TPS 波动** | 力按 tick 施加（Δt 固定 1/20 s），不按墙钟时间缩放；卡顿时单位时间受力自然减少，可接受 |
| 7.12 | **玩家施力落地性** | 对玩家走服务端 `setDeltaMovement`；若运行期验证 vanilla 不同步该速度给客户端 → 退化方案：对玩家改用逐 tick 位置修正（**实现期风险项**，M3 冒烟确认） |
| 7.13 | **跨门瞬间的区域衔接** | 区域取 t ∈ (0, L]，门平面 t=0 只归属一侧各算一次，两侧不重叠；实体过门后由"吸"侧无缝切换到"吹"侧，方向连续，无双侧同时施力导致的振荡 |
| 7.14 | **门被破坏 / 实体移除** | 同 7.5；另需在门实体移除监听中立刻清状态，不等心跳 |

---

## 8. 单测计划

目标类拆分（便于纯 JVM 单测，不依赖 Minecraft 运行时）：
`WindFormula`（公式 1/2/3/4/14）、`WindRegion`（公式 11–13 与判定）、
`WindConfig`（解析/回退）、`WindSyncPolicy`（发包判定）、
`PressureSampler`（公式 9/10 与回退，气压数据用假接口注入）。
测试放 `src/test/java/...`，JUnit 5。

### 8.1 公式采样（WindFormula）

| 用例 | 输入 | 期望 |
|---|---|---|
| 零压差 | ΔP = 0 | v = 0 |
| 阈值下 | ΔP = 0.0049 atm | v = 0（静默） |
| 阈值上（严格边界） | ΔP = 0.005 atm | v ≈ 10.06 m/s（**非** 0，验证 `<` 语义） |
| 正常值 | ΔP = 0.01, k=0.35, ρ=1.225 | v = 14.23 ± 0.01 m/s |
| 负压差 | ΔP = −0.01 | v = −14.23 ± 0.01（符号反） |
| 大压差截断 | ΔP = 1.0 | 公式值 142.32 → clamp 后 = maxWindSpeed(50) |
| k=0 | k = 0, ΔP = 0.5 | v = 0 |
| 比例性 | ΔP 翻倍 | \|v\| × √2（±1e-9） |

### 8.2 力与离散化（WindFormula）

| 用例 | 输入 | 期望 |
|---|---|---|
| 基础阻力 | V=10, A=1, Cd=1, ρ=1.225 | F = 61.25 N |
| 逐 tick | 上行, m=60, Δt=1/20 | a = 1.02083 m/s², Δv = 0.051042 m/s |
| 相对速度 | 实体与风同速同向 | v_rel = 0 → F = 0 |
| 投影面积（横吹） | 0.6×1.8×0.6, û=(1,0,0) | A = 1.08 m² |
| 投影面积（竖吹） | 同上, û=(0,1,0) | A = 0.36 m² |
| 加速度截断 | a 算得 50, maxAccel=20 | 施加 20 |
| NaN 输入 | v_rel 含 NaN | 输出跳过（返回 empty），不产生 NaN 位移 |
| 结构受力 | V₀=14.23, w=2, h=3, scale=1 | F_s = 0.6125×6×202.5 ≈ 743.9 N；J = F_s/20 |

### 8.3 区域几何（WindRegion）

- L：w=2,h=3 → L = min(8, 3) = 3；w=16,h=4 → L = 8（封顶生效）。
- mouth 截面：t=0 处恰为 w×h；t=L/2、β=0.25 → w(t)=2×(1+0.125)=2.25（w=2 例）。
- 点判定：中心线上 t=0.5 在区域内；t=L 边界**不含**；t>L 排除；
  |x| > w(t)/2 排除；旋转 45° 的门用顶点 AABB 粗筛后精确判定一致。

### 8.4 配置解析（WindConfig）

- 缺文件 → 全部 25 项默认值。
- `k = -1` / `rho = 0` / `epsilon = -0.001` → 各自回退默认 + WARN。
- `k = 0.5` 字符串解析成功；`k = "abc"` → 回退默认。
- 越界 `particleRate = 999` → 夹到 64（范围上界）。
- `NaN` 浮点字面量 → 回退默认。

### 8.5 气压回退（PressureSampler）

- 无曲线维度 → P = 1.0×1.0 = 1.0 atm；空曲线 → evaluate = 1.0。
- 曲线端点外 y → 取端值（Sable 语义，假曲线复刻验证包装层未破坏它）。
- 两侧均回退同值 → ΔP = 0 → 静默。
- y = NaN → 该 tick 跳过。

### 8.6 同步策略（WindSyncPolicy）

- V₀ 变化 0.04 m/s（< 0.05）→ 不发；0.06 → 发。
- active 翻转 / 方向翻转 → 立即发（即使 V₀ 未变）。
- 激活中每 20 tick 发一次心跳；inactive 且无变化 → 不发。
- inactive 转换 → 发一个 active=0 终止包且只发一次。
- 乱序包：serverTick 较旧 → 客户端丢弃。

---

## 9. 与 ImmPtl / Sable 的接口假设

### 9.1 ImmPtl 门实体数据（本地源码已核对）

`qouteall.imm_ptl.core.portal.Portal`（基线 6.0.7，
本仓库源码）已确认可用字段/方法：

| 需求 | API | 源码位置 |
|---|---|---|
| 门宽/高/厚 | `protected double width/height/thickness` | Portal.java:110–112 |
| 局部轴 | `protected Vec3 axisW/axisH` | Portal.java:114–115 |
| 外法线 | `public Vec3 getNormal()` | Portal.java:466 |
| 目标维度 | `public ResourceKey<Level> dimensionTo` | Portal.java:117 |
| 目标位置（全局坐标） | `protected Vec3 destination` | Portal.java:119 |
| 缩放 / 旋转 | `protected double scaling`、`DQuaternion rotation`；`getScale()` | Portal.java:136/134、:656 |

假设与待确认项：

- **A1（门对关联）**：由 A 门拿到关联 B 门实体（用于 B 侧法线与真实位姿）的
  API 名称（`getDestinationPortal` / PortalPair 之类）**实现期确认**；拿不到 B
  实体时按 7.6 回退 `destination` 字段。
- **A2（width/height 是否含 scaling）**：实现期与渲染路径对照一次，若不含则
  统一乘 `getScale()`（已在 7.4 写明规则）。
- **A3（区域/采样每 tick 重算）**：门是 Entity，位置/法线随 tick 更新直接读取，
  无需额外订阅。

### 9.2 Sable 接口

已确认（Sable 源码镜像，`physics/config/dimension_physics/`）：

- `DimensionPhysics` record 字段与 `DEFAULT_PRESSURE = 1.0`（§2.2）；
- `BezierResourceFunction.evaluateFunction(y)` 的空曲线/端点/非负语义（§2.2）；
- 单位为 atm 倍数（本文物理解读依据）。

**TBD（依赖 task-2 产出 `docs/design/spike-s2-sable-api.md`，撰写本文时尚未完成）**：

| # | TBD 项 | 影响 |
|---|---|---|
| T1 | 服务端/客户端按 (dimension, y) 查询气压的确切入口（注册表 / `ClientboundDimensionPhysicsPacket` 读取路径）；Create: Aeronautics 是否另有封装 | §2.2 公式 9 的调用代码；7.2 回退语义 |
| T2 | `ForceTotal.applyImpulseAtPoint` 的获取路径、事件时机（`SablePrePhysicsTickEvent`？）、参数坐标系（plot 局部）、Δt_physics | §1.4 公式 7 的调用模板 |
| T3 | 位姿投影 API（`logicalPose()/lastPose()/projectOutOfSubLevel` 等）与门附着结构时 C_i/n̂_i 的计算方式 | §2.1 公式 8、7.7 |
| T4 | 气压单位是否确为 atm（而非 Pa 或无量纲倍数） | §头部单位换算常数 101325 |

**M3 开工前置条件：T1–T3 必须由 spike-s2 关闭；T4 若结论不同，只改公式 1 的
换算常数与配置单位标注，不影响结构。**

---

## 附录 A：本文引用的公式编号索引

| 编号 | 内容 | 章节 |
|---|---|---|
| 1 | 伯努利风速 v = sgn(ΔP)·k·√(2\|ΔP\|·101325/ρ) | 1.1 |
| 2 | 相对风速 v_rel | 1.3 |
| 3 | 阻力 F = ½ρCd·A_proj·\|v_rel\|·v_rel | 1.3 |
| 4 | 碰撞箱投影面积 A_proj | 1.3 |
| 5–6 | 加速度与逐 tick 离散化 | 1.3 |
| 7 | 结构受力 F_s 与冲量 J | 1.4 |
| 8 | 采样点 S_i = C_i + n̂_i·d | 2.1 |
| 9–10 | 气压 P_i 与 ΔP | 2.2–2.3 |
| 11–13 | 锥形区域 R_i、锥度、长度 L | 3.1 |
| 14 | 区内风速 V(t) | 3.2 |
| 15 | 粒子生成速率 N | 5.1 |
| 16 | 音量 volume | 5.2 |
