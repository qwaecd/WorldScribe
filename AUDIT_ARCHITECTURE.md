# WorldScribe 架构与事件模型

WorldScribe 是 Minecraft 1.21.1 的 NeoForge 服务端审计模组，当前开发环境为 NeoForge 21.1.269 和 Java 21。管理员可以按格位或玩家追查操作、实际变化及其执行者。服主需要接入新方块时，可以单独编写附属，沿用主包的定位、存储和查询。

[记录范围与命令](docs/README.md) · [附属 API](AUDIT_EVENT_API.md) · [运维手册](docs/operations.md)

## 主包与附属

[主工程](settings.gradle)只有两个编译模块。NeoForge 根项目依赖纯 Java 子项目 `:audit`。[主包构建](build.gradle)把两者的类放入同一个 JAR，并内嵌 SQLite JDBC 驱动。审计核心可以脱离 Minecraft 测试，附属作者只需要一份主包就能引用全部公开接口。

| 代码位置 | 职责 |
| --- | --- |
| [NeoForge 根项目](src/main/java/cn/qwaecd/worldscribe) | `bootstrap`、`config` 按服务器装配服务。`bridge` 收集附属声明、绑定会话并解析位置。`capture`、`mixin` 采集原版操作。`command` 负责管理命令和展示 |
| [纯 Java 核心](audit/src/main/java/cn/qwaecd/worldscribe/core) | 管理类型与写入授权，校验事件，限制队列，处理重试、查询和可见范围。通过 `AuditStore` 访问存储 |
| [SQLite 实现](audit/src/main/java/cn/qwaecd/worldscribe/storage/sqlite) | 在 `:audit` 内实现 `AuditStore`，负责数据库约束、事务、索引、历史读取与提交结果核对 |

`compat/` 下的附属各自构建，编译时引用主包和各自需要的模组。主包不依赖 Create、Sable 或航空学。采集操作和解析位置可以独立组合。额外的 `bundleJar` 任务通过 NeoForge Jar-in-Jar 将三个附属及 SQLite 驱动内嵌到主包，保留各自的模组 ID、依赖检查和 Mixin。

以船上调速为例，玩家把转速控制器的目标值从 16 调到 64 RPM。

1. [Create 附属](compat/create/README.md)确认设定确实改变，提交玩家、方块和实际前后值。同一套采集逻辑也用于地面。
2. 主包把方块存储格交给已注册的解析器。[Sable 附属](compat/sable/README.md)识别船体，给出子空间 UUID 和局部格。原版方块也能使用这套定位。
3. 核心保存一条 `ws_create:target_speed` 事件。船开走后，管理员仍能从船上同一格查到这次设置。

[航空学附属](compat/aeronautics/README.md)依赖主包和 Sable 定位附属，另行采集船体、Simulated 和航空学操作。仅追查船上调速时，无需安装航空学审计附属。

### Create 为什么在设置生效处采集

转速控制器和创造马达都经过 [KineticScrollValueBehaviour.setValueSettings](compat/create/src/main/java/cn/qwaecd/worldscribe/create/mixin/KineticScrollValueBehaviourMixin.java)。只看设置包会漏掉剪贴板粘贴，底层赋值又缺少玩家信息。附属在这个共用入口包围原调用，保留 Create 自己的回调和限幅逻辑。

[CreateAudit](compat/create/src/main/java/cn/qwaecd/worldscribe/create/CreateAudit.java) 核对在线玩家、方块实体及行为实例，分别读取控制器的 `targetSpeed` 和马达的 `generatedSpeed` 设置。[SpeedCapture](compat/create/src/main/java/cn/qwaecd/worldscribe/create/SpeedCapture.java) 只在原调用正常返回、前后仍是同一目标且数值变化时提交。同一行为递归调用导致归属不清时跳过。由此能确认带符号的最终设定值，无法区分面板和粘贴，也无法据此得出动力网络的实际转速。

## 一次操作如何表示

一个 [AuditEvent](audit/src/main/java/cn/qwaecd/worldscribe/api/AuditEvent.java) 表示一次已确认的操作，或多次逐一确认后合并的同类操作。同一次操作涉及的多个目标共享事件键，整条受理、提交或拒绝。例如双格门的上下两格各有一条事实，查任一格都能找到同一次放置。一次点击也可能触发多个独立结果。

| 字段 | 含义 |
| --- | --- |
| `EventKey(scope, producer, eventId)` | 存档范围、实际提交方和操作 ID 共同确定身份。存档目录中的 `worldscribe/scope` 跨重启保留 |
| `type`、`sourceMod` | 类型键与修订号表示操作语义，来源表示操作所属模组。例如 `ws_create` 可为 `create` 的操作复用 `worldscribe:block_break` |
| `occurredMillis`、`observationStartMillis` | UTC 毫秒时间。区间观察另存起点，避免把两次观察之间的差异说成某一瞬间发生的动作 |
| `aggregation` | 仅合并事件记录首次操作时间和操作次数，`occurredMillis` 为末次操作时间。与区间观察互斥 |
| `roles` | 谁参与、以什么身份参与、依据是直接证据还是推断。没有可靠执行者时可留空 |
| `facts` | 至少一条。每条独立描述一个目标、依据、变化和可选的事发世界格 |
| `correlationId`、`parent`、`payload` | 可选的关联标识、同存档父事件键和带编码版本的扩展数据。通用查询所需的信息放在公共字段里 |

### 执行者与受影响对象

`Ref` 用稳定 ID、格位或两者标识对象。方块注册键可以说明方块种类，无法单独区分两台同型机器。

`Role` 表示参与者，`Evidence.DIRECT` 和 `INFERRED` 区分直接证据与推断。机器执行作业时，能确认的执行者可能只有机器。设备所有权、附近有人或曾有玩家配置过设备都不足以证明这次操作由该玩家发起。按角色或玩家筛选只命中直接证据。

`Target` 表示受影响对象及其属性，还可指定部位或受影响的成员。被操作的人或物可以作为目标，不能据此推断其执行了操作。

### 三种事实

业务类型按命名空间扩展，核心只需理解三种变化。SQLite 保存类型的历史名称、标签和单位，移除附属后仍能解释旧记录，无需加载目标模组的 Java 类。

| 变化 | 能证明什么 |
| --- | --- |
| `State` | 状态从一个值变到另一个值，例如目标转速发生变化。前后值相同时没有变更 |
| `Amount` | 指定资源和单位的有符号数量变化。`STOCK` 表示存量变化，`HANDLED` 表示接口实际处理量。仅有接口回执时无法推算两端库存 |
| `Occurrence` | 已确认动作发生，例如成功开始拖拽。无需虚构状态差或数量。只读操作不记 |

例如机器从 A 搬到 B 共 12 个铁锭，核实两端后，在同一事件内记录 A 减 12、B 加 12。两条事实共享事件内的搬运编号，要求目标不同、资源与单位相同、数量互为相反数。搬运量是 12。只观察到一端时只记录有依据的变化，不能靠相邻时间的增减推定搬运。

## 格位与事发地点

[Position](audit/src/main/java/cn/qwaecd/worldscribe/api/Position.java) 由维度、定位方案、实例和整数坐标组成。每个有位置的目标只用一个主格位。地面使用 `worldscribe:world`、空实例和世界坐标。移动空间使用父维度、带版本的定位方案、稳定实例和局部坐标。

方块移动后要能查到原格，调查某个地点时又可能需要当时的世界位置。两种需求分别由主格位和可选样本支持。

| 查询 | 依据 |
| --- | --- |
| `at` | 按当前存储格解析主格位。船上的方块使用实际存储格，单凭投影点无法确定归属 |
| `local` | 直接使用方案、实例与局部格。船体卸载后仍可读取历史 |
| `incident` | 合并该世界格的地面事实和具有该格样本的局部事实，同一事件只出现一次 |

SQLite 的 `space` 表复用空间身份，事实通过空间 ID 和坐标查点。`recordWorldSample` 默认关闭，只有取得投影的局部事实才在 `world_sample` 中增加一行。普通地面操作没有第二份位置数据。移动和旋转不会重写历史。装拆或分裂改变格位身份时，只关联能核实的迁移端点。可选航迹独立于事发地采样，详见 [Sable 记录范围](docs/sable.md)。

### Sable 如何固定船上的一格

[PlotResolver](compat/sable/src/main/java/cn/qwaecd/worldscribe/sable/PlotResolver.java) 使用 `ws_sable:plot_center_v1`。在同一维度内，它先区分地面和 Sable 预留的存储区，再核对已加载的 plot、所属子空间及 UUID 反查结果。存储区内没有有效归属时拒绝定位，避免把船上操作记到地面。

- **局部格**取原存储格减去 `plot.getCenterBlock()` 的整数差。原点不随船的旋转、平移或质心调整而变化。子空间 UUID 区分先后占用同一存储区的船。改变原点约定会改变历史格位的含义，必须区分方案版本。
- **事发地样本**用当时的 `logicalPose()` 变换原存储格的中心，再逐轴向下取整。姿态变换接收存储坐标，传入已减去原点的局部格会重复偏移。样本只代表中心所在的一格。投影无效时保留已确定的局部格。

## 从采集到查询

主包通过 NeoForge 的 `COMMON` 配置读取 `config/worldscribe-common.toml`，避免向玩家同步服务端磁盘路径。服务启动时取得一次不可变配置，权限、写入参数和数据库位置在本次会话内保持一致。存档内的 `worldscribe/scope` 标识世界，外置审计目录用同一个标识校验归属。切换目录不会迁移历史，详见[运维手册](docs/operations.md)。

主包只对[容器存取](docs/vanilla.md#连续存取如何合并)做跨点击合并。[MenuCapture](src/main/java/cn/qwaecd/worldscribe/capture/items/MenuCapture.java) 逐次核对库存，避免把同时发生的漏斗搬运算到玩家名下。[ContainerBuffer](src/main/java/cn/qwaecd/worldscribe/capture/items/ContainerBuffer.java) 在游戏线程暂存变化量，以单调时钟限制窗口，保留每次采集时取得的目标和物品身份，不持有菜单、玩家或物品栈。关箱、离线、停服和命中缓冲的管理查询会提前提交。SQLite 只为合并事件在 `aggregation` 表写一行。

1. **服务端确认结果。** 在游戏线程读取玩家、目标、位置与实际值。破坏和迁移可能使原格失去归属，因此先冻结来源，成功后再提交。取消、模拟或未生效的请求不生成对应变化。队列只接收值快照。
2. **内存受理。** [写入队列](audit/src/main/java/cn/qwaecd/worldscribe/core/WriteQueue.java)校验整条事件并同时限制条数和估算字节，在途批次仍占额度。游戏线程无需等待磁盘。过载时整条拒绝并按提交方计数，强退可能丢失尚未提交的事件。
3. **后台提交。** 单写线程按条数、字节和最老事件等待时间组批。SQLite 使用 WAL 和 FULL 同步，在事务内写入事件、角色、事实和样本。结果不明时先按原键核验，仅对确认缺失的记录重试。必要时拆分失败批次以隔离坏事件，同一事件的事实始终一起处理。
4. **按事件分页。** [查询实现](audit/src/main/java/cn/qwaecd/worldscribe/storage/sqlite/Search.java)先按条件选出不同的事件，再在同一读取快照中展开可见明细。格位、资源和方向等条件须落在同一条事实上，避免把搬运另一端的增量算到当前格。按发生时间、入库序号倒序排列，续页沿用首屏的入库序号上限。
5. **权限与关闭。** [读取服务](audit/src/main/java/cn/qwaecd/worldscribe/core/ReadService.java)在筛选和展开时都限制可见范围。命令展示前再次检查会话与权限。[停服](src/main/java/cn/qwaecd/worldscribe/bootstrap/ServerAudits.java)时停止受理，通知附属解绑，限时排空并报告未确认量。

批次、队列、积压告警和恢复方式见[运维手册](docs/operations.md)。数据库表和内部序号属于存储实现，附属使用[公开接口](AUDIT_EVENT_API.md)。
