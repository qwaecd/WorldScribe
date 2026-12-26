# WorldScribe · C2 Sable 移动空间定位设计

**C2 原版方块验收通过 · 2026-12-26**　基于 [C2 开发计划](AUDIT_DEVELOPMENT_PLAN.md)、主包 P5 和 [C1 独立附属](compat/create/README.md)。锁定 Minecraft 1.21.1、NeoForge 21.1.268、Sable **2.0.5**、Sable Companion **1.6.0**。[Sable 发布标签](https://github.com/ryanhcode/sable/tags)对应[提交 6966d29](https://github.com/ryanhcode/sable/commit/6966d2928340de7631abcecf8549904b877df0a8)。已完成独立构建、单元测试和 [MC-Test 专服验收](AUDIT_ACCEPTANCE.md#c2)。

**[独立附属](compat/sable/README.md)的模组 ID 为 `ws_sable`。** 只注册一个 [`BlockResolver`](src/main/java/cn/qwaecd/worldscribe/api/neoforge/BlockResolver.java)。已有的原版采集和 Create 调速采集原样使用。首版无需新增宿主 API、Mixin、数据库表、位置缓存或每 tick 的任务。

## 1. 船移动以后，历史跟哪一格走

管理员查的是**某个子空间内固定的一格**。同一格拆掉旧机器再装新机器，能看到两次操作。一艘船可以有多个子空间，整船名称、实体编号和物主都不用于定位。

| 量 | 取值 | 用途 |
|---|---|---|
| `p` 存储格 | 服务端实际操作、方块实体或命中结果提供的原始 `BlockPos` | 查归属、取样、现场查点。它可能距玩家的世界坐标数千万格 |
| `U` 子空间身份 | `sub.getUniqueId().toString()` | 区分不同子空间和重用同一存储区域的新实例 |
| `O` 局部原点 | `sub.getPlot().getCenterBlock()` | 使用 2.0.5 的整数锚点，轴向沿用存储格的 X、Y、Z |
| `L` 局部格 | `p.subtract(O)` | 主格位坐标，允许负值。移动、旋转、改名或质心变化不改变它 |
| `W` 事发世界格 | 采集格位时，把 `p` 的中心用服务端当时的逻辑姿态投到父世界，再逐轴向下取整 | 仅在开启采样且投影可信时随该条事实保存 |

完整查点键为 **`(scope, 父维度, ws_sable:plot_center_v1, U, Lx, Ly, Lz)`**。宿主提供存档范围和父维度。解析器只返回实例、局部格和可选投影函数。Sable 使用父世界内的独立存储区域（plot），本方案不建立虚构维度。[主包的 Position](audit/src/main/java/cn/qwaecd/worldscribe/api/Position.java)和[空间表](audit/src/main/java/cn/qwaecd/worldscribe/storage/sqlite/Schema.java)已能表达整个键。

### 用同一个方块核对两种查询

按默认主世界高度和第一个 plot 举例，`O=(20481032,128,20481032)`，`p=(20481030,129,20481035)`。设旋转支点在原点格中心，缩放为 1，世界中的支点从 `(-10.25,70.25,20.75)` 移到 `(100.25,70.25,-10.75)`，并绕 Y 轴正向旋转 90°。

| 状态 | 局部格 L | 世界中的格中心 | 向下取整后的世界格 |
|---|---|---|---|
| 在甲地发生操作 | `(-2,1,3)` | `(-12.25,71.25,23.75)` | `(-13,71,23)` |
| 移至乙地并旋转 | `(-2,1,3)` | `(103.25,71.25,-8.75)` | `(103,71,-9)` |

移动本身不生成事件。在乙地查船上同格，仍应命中甲地的操作。如果操作时开启了采样，按甲地可查到同一事件，按乙地查不到这一条。历史样本不会随船更新。关闭采样时两处的事发地查询都不应命中这条船上记录。

## 2. 怎样可靠识别归属

在模组构造期经 `WorldScribeApi.attach(bus, self)` 取得 [`AuditAddon`](src/main/java/cn/qwaecd/worldscribe/api/neoforge/AuditAddon.java)，注册 `ws_sable:plot_center_v1`。调用发生在服务端游戏线程，直接使用宿主传入的维度和不可变存储格。流程按下表的先后顺序执行。

| 检查 | 结果或下一步 |
|---|---|
| `SubLevelContainer.getContainer(level)` 缺失或容器与传入维度实例不符 | `Unresolved`。此附属已声明必需 Sable，此时不能可靠识别格网边界 |
| 容器有效，`!grid.inBounds(p)` | `NotApplicable.INSTANCE`，留给其他解析器或普通世界格。地面路径到此结束 |
| 在格网内，`grid.getPlot(new ChunkPos(p))` 为空，或 plot 不包含 `p` 的 X、Z | `Unresolved`。可能为空槽、已卸载或正在装卸，绝不能按地面写入 |
| `sub = plot.getSubLevel()` 为空、已标记移除、`sub.getLevel() != level` 或 `sub.getPlot() != plot` | `Unresolved`，丢弃本次不可信的归属 |
| UUID 缺失或 `grid.getSubLevel(U) != sub` | `Unresolved`。按 UUID 回查时传 UUID 对象，确认两条索引指向同一实例 |
| 全部通过 | `Local(U.toString(), p.subtract(plot.getCenterBlock()), 投影函数)`。唯一认领、冲突处理和样本开关由宿主统一处理 |

[容器的格网检查](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/api/sublevel/SubLevelContainer.java#L330-L379)中 `inBounds(BlockPos)` 接受方块坐标，`inBounds(int,int)` 和 `getPlot(int,int)` 接受**区块**坐标。`getSubLevel(int,int)` 又要求[相对格网的 plot 编号](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/api/sublevel/SubLevelContainer.java#L199-L225)。优先使用表中的对象重载。只调用 [`getContaining`](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/ActiveSableCompanion.java#L67-L120) 得到空值，无法区分普通地面、缺少容器和格网内没有有效归属。

- **一次解析只查现有索引**。不扫描所有子空间，不按包围盒、最近船、脚下结构或投影到某一格来猜归属，不为历史查询加载区块。已加载的 plot 能确定格位归属时，查已拆掉的方块也无需该格现在仍有方块。写入成功条件仍由各采集方判断。
- **写入时机**。[原版破坏](src/main/java/cn/qwaecd/worldscribe/capture/BlockCapture.java)在移除前冻结位置，成功后提交，尤其适用于拆掉最后一格。放置在确认成功后按各实际变更格定位。[Create 调速](compat/create/src/main/java/cn/qwaecd/worldscribe/create/CreateAudit.java)经 `changed` 交出方块实体的真实位置，定位附属不监听操作，也不重复提交。
- **异常处理**。[Locations](src/main/java/cn/qwaecd/worldscribe/bridge/Locations.java)对未解析和多方认领拒绝定位并计数，查点提示无法定位。若一条操作中某个必要格位不可信，不应只提交剩下的格位。不要让审计失败中断或重放游戏动作。

## 3. 哪些变化能延续历史

[区域装配](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/command/SableAssembleCommands.java#L274-L297)选取锚点，[装配助手](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/api/SubLevelAssemblyHelper.java#L97-L139)把锚点搬到 plot 中心，再设置姿态和质心。2.0.5 的 [`getCenterBlock()`](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/plot/LevelPlot.java#L123-L139)使用[中心区块](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/plot/LevelPlot.java#L291-L296)的最小 X、Z 各加 8，Y 为该维度最小和最大建造高度之和作整数除二。它和结构包围盒的中心、当前质心及旋转支点可以不同。坐标算法已有版本号，不把默认原点、主世界 Y=128 或 plot 宽度写死在解析器中。

| 情况 | 源码依据与处理 |
|---|---|
| 移动、转向、增减载荷 | 原点只依赖 plot 和维度高度。仍在同一实例同一存储格就沿用原键，不反向旋转整数偏移 |
| 正常卸载与重载 | [卸载流程](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/storage/holding/SubLevelHoldingChunkMap.java#L604-L625)保存数据后移出活动容器。[容器移除](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/api/sublevel/SubLevelContainer.java#L481-L498)在 `UNLOADED` 时保留占用。卸载期间用 `local` 查询，`at` 不得借空槽生成地面记录 |
| 正常存盘重启 | [保存 UUID 和姿态](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/storage/serialization/SubLevelSerializer.java#L42-L57)，[保存相对 plot 编号和大小](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/plot/ServerLevelPlot.java#L335-L341)。[读档](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/storage/serialization/SubLevelSerializer.java#L95-L175)用原 UUID 与编号重新分配，[恢复局部区块](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/plot/ServerLevelPlot.java#L422-L457)。本版本主世界实测原点、UUID、局部格和事件键均稳定 |
| 真正移除、拆装、复制、分裂 | [新分配](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/api/sublevel/SubLevelContainer.java#L232-L266)会生成新 UUID。[结构分裂](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/plot/heat/SubLevelHeatMapManager.java#L230-L252)可能重新装配部分方块。只认实际 UUID。保留原 UUID 的部分保留原格历史，分到新 UUID 的部分独立起算。地面到船上的装配也不追溯搬迁原地历史 |
| 升级 Sable 或改变维度高度 | 先用存档副本复核 UUID、锚点和同一方块相对偏移。`log_size` 不匹配会触发 Sable 的加载检查。若局部格的语义变化，另开方案版本，旧版本继续走 `local` 查询 |

不为每个审计目标创建 Sable 的 `TrackingPoint`。[跟踪点会单独写入存档](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/tracking_points/SubLevelTrackingPointSavedData.java#L150-L173)，[装配时还会转移和改写](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/api/SubLevelAssemblyHelper.java#L279-L295)。历史证据需要保留操作当时的对象和位置。以后确需跨拆装追踪，可另记一次有明确来源和去向的搬迁操作。

## 4. 事发地采样

选择已核实归属的 `sub.logicalPose()`，按 [Sable 服务端的投影方式](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/ActiveSableCompanion.java#L170-L205)变换 `Vec3.atCenterOf(p)`。Companion 1.6.0 的 `Pose3dc.transformPosition` 先减旋转支点，逐轴缩放，应用四元数，再加世界位置。输入必须是 **原始存储格中心**。把 `L` 送入同一变换会再减一次存储坐标中的旋转支点。[Companion 的位置与姿态接口](https://github.com/ryanhcode/sable-companion)

1. 返回延迟计算的 `Supplier<BlockPos>`。主包在唯一归属、写入且 `recordWorldSample=true` 时才同步求值。查点、地面路径和关闭采样时不求姿态。使用双精度计算，避免在两千万量级的存储坐标上先转浮点单精度。
2. 逐轴检查结果是否有限、向下取整能否存入整数，再用 `BlockPos.containing`。例如 −0.2 属于 −1。出现非有限值、溢出或投影异常，样本缺失并诊断，保留可信的主格位。不要把失败的投影填成零点或存储坐标。
3. 只把本次得到的不可变整数格交给后台。旋转后的方块可能跨多个世界格，样本只代表中心所在格。主格位依赖现有 `space` 唯一键复用 UUID，开启采样后才有对应的 `world_sample` 行。[现有写入路径](audit/src/main/java/cn/qwaecd/worldscribe/storage/sqlite/EventWriter.java)

## 5. 管理员如何查到船上的格子

[现有命令](src/main/java/cn/qwaecd/worldscribe/command/AuditCommands.java)的 `at` 要求三个坐标参数，不会自行读取准星。[Sable 的射线逻辑](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/mixin/clip_overwrite/BlockGetterMixin.java#L101-L134)会把射线逆变换到各候选结构，选中的方块命中结果保留存储坐标。用 `BlockHitResult.getBlockPos()` 取得 `p`。玩家看见的世界格可能同时有地面、多个结构或多个旋转方块，单凭三个世界整数无法唯一反推船上目标。

| 已掌握的信息 | 查询方法 |
|---|---|
| 服务端确认的实际存储格 | `/worldscribe at 20481030 129 20481035`，示例数字仅适用于第 1 节场景 |
| 已加载的实例 UUID 和局部偏移 | `/execute centered_in_sub_level <UUID> run worldscribe at ~-2 ~1 ~3`，利用 Sable 提供的[原点命令](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/mixin/command/ExecuteCommandMixin.java#L81-L94)验证现场解析。已在专服使用偏移 `~-1 ~ ~1` 命中原放置事件 |
| 只有事件明细、船已卸载或附属已移除 | `/worldscribe local ws_sable:plot_center_v1 <UUID> -2 1 3`，在原父维度按已存逻辑键查询，不访问活动结构 |
| 已知事故发生时的世界地点 | `/worldscribe incident -13 71 23`，检查地面记录与当时确有此样本的记录。移动到乙地后不补写样本 |

`/sable info @v` 由有权限玩家获取[视线中的子空间](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/command/argument/selector/SubLevelTargetSelector.java#L96-L111)，不提供命中格相对偏移。C2 首轮用实际命中坐标和 `local` 交叉核对。若要做到服主瞄准后直接查询，建议后续给主包增加通用 `/worldscribe look`，复用原权限、筛选和分页，在服务端射线命中方块后调用 `WorldScribeApi.position`。未命中时直接提示。这个便利命令不依赖 Sable，也不影响 C2 的定位方案。

## 6. 构建、安装与缺少解析器的行为

参照 `D:\forgeDev\modsmanager-1.21.1` 的 `gradle.properties` 和 `build.gradle` 选版本，沿用 [C1 的独立工程组织](compat/create/build.gradle)。[`compat/sable/` 自带构建文件](compat/sable/build.gradle)，使用根 Wrapper 的 `-p compat/sable` 单独构建。只在附属引入 [RyanHCode Maven](https://maven.ryanhcode.dev/releases/)，外部模组依赖关闭传递。根项目、`:audit` 和 `compat/create` 均不增加依赖。

| 依赖 | 编译 | 开发游戏运行 |
|---|---|---|
| 已构建的 P5 主包 `worldscribe-1.0.0.jar` | `compileOnly files(...)`，核对 [P5 构件摘要](AUDIT_ACCEPTANCE.md#c1) | `localRuntime` |
| `dev.ryanhcode.sable:sable-neoforge-1.21.1:2.0.5` | `compileOnly`，用于容器、plot、子空间 | `localRuntime`，加载完整包 |
| `dev.ryanhcode.sable-companion:sable-companion-common-1.21.1:1.6.0` | `compileOnly`，提供 `SubLevelAccess` 和 `Pose3d`。离线 JVM 测试若直接用姿态类，也需放进测试类路径 | 完整 Sable 已内嵌，不再单独安装 |

附属 TOML 声明 `worldscribe` 和 `sable` 为必需前置，Sable 范围锁定 `[2.0.5]`。该版完整包还内嵌 Rapier 2.0.5 和 Veil 4.3.2，不额外复制参考项目单列的 Veil 4.0.1。Companion 提供姿态与身份接口，但没有 `LevelPlot.getCenterBlock()`，仅靠 Companion 不能实现本方案。C2 实测两端安装 Sable，审计附属仅专服安装。C3 使用原 C1 JAR 和航空学相关模组，版本清单见[联验记录](AUDIT_ACCEPTANCE.md#c3)。

安装了 `ws_sable` 却缺少必需前置或版本不匹配时，应由 NeoForge 在加载阶段明确拒绝，验收时检查加载报告。以下几种情况讨论的是主包已能正常启动的服务器。

- **普通服**不安装此附属，不配置 Sable 为必需解析器。主包无须解析或加载 Sable，也不产生空间样本。
- **需要移动审计的服**在 `config/worldscribe.properties` 的 `requiredResolvers` 清单中加入 `ws_sable:plot_center_v1`，默认 `recordWorldSample=false`。启动后核对 `/worldscribe status` 的 `resolvers`、`missing` 和 `locationProblems`。若必需解析器未注册，当前主包会暂停**全服实时方块定位，包括地面**。历史仍可按 `local` 或 `incident` 读取。
- **没有配置必需方案且忘装附属**时，主包无法识别 Sable 的私有坐标，可能把存储格当成地面。若附属已注册，只是某一格的归属不明，则只影响对应操作。不要在运行中以清空必需清单来消除告警。

## 7. 测试范围与复现

### 调研阶段的离线试验

在 `temp/c2-research/` 用 JDK 21.0.11、Gradle 9.2.1、ModDevGradle 2.0.151 编译临时工程，使用本机缓存的真实模组和主包。Sable 完整包 SHA-256 为 `c8710f85bc780bbf523e6726ceaaf76dd0b8c61479db497b382c6bb34317e7ab`。内嵌 Companion 和独立编译构件逐字节相同。

- 已编译解析器注册、取容器、按区块取 plot、UUID 反查、读取原点和投影签名。省略 Companion 时编译器找不到 `Pose3d`，补齐后编译通过。临时 JAR 仅含试验类，POM 和 Gradle 发布变体没有传递依赖。
- **14 项离线断言通过**。使用 Sable 容器和 plot 的最小测试子类核对默认格网半开边界、内部空槽、中心区块与负偏移。用真实 Companion `Pose3d` 核对第 1 节算例、旋转、缩放、错误局部输入、角点差异、旧样本不变与异常数值。试验指定了主世界原点高度 128，未构造真实 `ServerLevel`，不能据此声称实际读档后原点稳定。
- 离线试验与正式验收分开记录。[复现步骤](compat/sable/README.md)给出实际服的坐标、操作顺序和数据库检查方式。

### 正式附属的自动化测试

[附属单元测试](compat/sable/src/test/java/cn/qwaecd/worldscribe/sable/PlotResolverTest.java)用预先算好的数值断言结果，8 项全部通过。覆盖格网外、内外边界、空槽、移除标记、维度或 UUID 回查不一致，以及同一偏移在不同实例下的隔离。验证投影只在宿主请求时求值。主包的[定位测试](src/test/java/cn/qwaecd/worldscribe/bridge/LocationsTest.java)覆盖样本失败降级。专服实测了冲突、空槽、复用、缺失、装配、射线命中和持久化。未在游戏中人为写入非法姿态。

### 最小 MC-Test 验收顺序

1. **先验证原版放置和破坏**。独立超平坦专服仅加 Sable、`ws_sable` 与测试平台。检查 TCP 和 Sable 可能启动的[同端口 UDP 监听](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/mixin/udp/ServerConnectionListenerMixin.java#L47-L80)均为回环。确认主包和解析器就绪、无 Create 与航空学。用 `/sable assemble area <from> <to>` 装配一座有明显朝向和非中心标记的多格平台。现有 [P5 测试控制器](examples/p5/p5_target/TestControls.java)只接受 `y=64`、`|x|,|z|≤16` 的地面范围，保持该夹具不变。
2. **建立独立对照值**。在测试环境用只读探针输出服务端实际命中 `p`、plot 原点 `O`、UUID、逻辑姿态和格中心投影。核对玩家看向的世界点、`mc_player.lookingAt.pos`、实际发生改变的格及服务器实值。MC-Test 1.21.1.1 的 `useOn` 和 `breakBlock` 按传入格构造操作，不能直接把世界投影格当成目标传入。先以命中确认的存储格测试，若工具转向干扰则按实际准星用键绑定操作。保存局部轴向和负偏移证据。
3. **关采样，移动与旋转**。非 OP 玩家在标记格放置方块，记录事件 ID。通过 [Sable 物理命令](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/command/SablePhysicsCommands.java#L70-L95)平移并绕 Y 轴旋转 90°，核对姿态已生效，再查船上同格。`at` 和 `local` 均命中原键，另一实例同偏移、地面同坐标均不命中，移动与改名不写事件。调整载荷后复查。由玩家拆除，原格即使已空也能查到破坏前位置。验证样本行数为零。
4. **开采样，跨负坐标**。在单独一轮让玩家于甲地操作，再移动至乙地。控制台在 `pending=0` 后用 `at`、`local`、`incident`、`show` 核对同一事件、执行者和前后值。只在甲地出现此次样本，历史无补录，数据库一条事实最多一条样本。另测投影失败保留主格位。
5. **分开验证卸载和重启**。清除测试强加载，玩家离开，确认服务端容器已查不到 UUID，不能只凭客户端看不见判断卸载。此时 `at` 报无法定位，`local` 仍可查。返回加载后和正常停服重启后分别对照 UUID、原点、局部偏移与事件键。显式测试相同 plot 槽位被新 UUID 复用、拆装或分裂，旧历史只属于原键。
6. **缺失与冲突**。分别测格网内空槽、标记移除、多解析器同时认领、必需解析器缺失及目标版本不符。核对诊断与历史读取，不强制加载数据。关服后只读核对 `space`、`fact`、`world_sample`，恢复配置、暂停和强加载状态，按 [AGENTS.md](AGENTS.md) 保留证据。[C3](AUDIT_ACCEPTANCE.md#c3)已用原 C1 和 C2 JAR 完成船上 16 → 64 RPM 联验。

针对第 3 步，按 2.0.5 的[旋转参数](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/command/SablePhysicsCommands.java#L157-L195)和[平移实现](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/command/SablePhysicsCommands.java#L267-L279)，可在隔离服用下列命令布置乙地。先替换成平台的实际 UUID。实服使用相同语法和不同的平移目标，详见[实际坐标](compat/sable/README.md)。

```text
/sable physics rotation <UUID> set axis 0 1 0 90
/sable physics translation <UUID> set 100.25 70.25 -10.75
```

平移设置的是结构的姿态位置。真实平台的旋转支点可能偏离原点格中心，操作后要用当时的支点、缩放和姿态独立算出预期世界格，不能照搬第 1 节的 `(103,71,-9)`。
