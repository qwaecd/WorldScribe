# WorldScribe 附属 API

附属在服务端确认操作结果，WorldScribe 负责定位、受理、存储与查询。编译时引用已构建的主模组 JAR，运行时由主包提供 API 类。附属不打包主包、SQLite 驱动或目标模组。

| 要接入的功能 | 使用的入口 | 现有示例 |
| --- | --- | --- |
| 真人修改一个方块的整数、开关或模式 | `forMod` 声明属性，`changed` 提交前后值 | [音高](examples/p5/p5_notes/NoteAudit.java)、[开关和模式](examples/p5/p5_controls/ControlAudit.java) |
| 机器作业、多格操作、物品搬运或自定义类型 | `use` 或 `define` 声明类型，绑定 `AuditWriter` | [机器破坏与双端搬运](examples/p5/p5_controls/MachineAudit.java) |
| 同一批方块在特殊空间中的归属 | `registerResolver` 注册定位方案 | [空间解析示例](examples/p5/p5_spaces/TestSpaces.java)、[Sable 定位](compat/sable/src/main/java/cn/qwaecd/worldscribe/sable/SableAudit.java) |
| 有权限的命令来源读取历史 | `WorldScribeApi.history` 与 `AuditReader` | [主包命令](src/main/java/cn/qwaecd/worldscribe/command/AuditCommands.java) |

公开接口在 [cn.qwaecd.worldscribe.api](audit/src/main/java/cn/qwaecd/worldscribe/api) 和 [cn.qwaecd.worldscribe.api.neoforge](src/main/java/cn/qwaecd/worldscribe/api/neoforge)。独立构建和依赖声明见[可编译示例](examples/p5/README.md)，各字段的含义见[架构与事件模型](AUDIT_ARCHITECTURE.md)。

## 给一个方块加审计

在附属模组构造函数中调用一次 `WorldScribeApi.attach(bus, self)`，使用自己的模组事件总线和 `ModContainer`。下面摘自音高示例，`Applied` 是目标模组在服务端确认生效后发出的回调。实际接入时替换为目标模组的完成点。

```java
var fields = WorldScribeApi.attach(bus, self).forMod("p5_target");
var note = fields.intSetting("p5_notes:note", "音高", "半音");
NeoForge.EVENT_BUS.addListener((Applied event) -> {
    if (event.before.is(Blocks.NOTE_BLOCK) && event.after.is(Blocks.NOTE_BLOCK)) {
        note.changed(event.player, event.player.serverLevel(), event.pos,
                event.before.getValue(NOTE), event.after.getValue(NOTE));
    }
});
```

- `p5_notes` 是提交方和类型命名空间，`p5_target` 是操作所属模组。设置入口定义修订号 1 的类型，带 `worldscribe:block_setting` 标签。开关用 `booleanSetting`，模式用 `keySetting` 和稳定的命名空间键。
- 在服务端游戏线程上传入在线真人、实际方块位置和生效前后值。也可调用 `changed(player, blockEntity, before, after)`。设置句柄可以跨存档保留，调用时由目标所在服务器确定当前会话。
- 主包补齐存档范围、事件 ID、时间、玩家 UUID、方块注册键和位置。相同值返回 `Unchanged`。假玩家不能使用真人入口。机器操作由通用入口明确执行者。
- 需要提交回执时使用 `changed(player, level, pos, before, after, observer)`。只拿到点击、请求值或模拟结果时不要提交。没有现成完成回调时，可参考 [Create 调速](compat/create/src/main/java/cn/qwaecd/worldscribe/create/SpeedCapture.java) 在目标模组的一处调用前后取值，避免同一操作由多层回调重复提交。

## 声明类型与绑定会话

加载期的声明通过 NeoForge IMC 交给主包。主包核对附属身份，先收集定义，再解析复用关系，最后冻结目录。重复挂接、命名空间冲突或无法解析的复用声明可能导致附属无法绑定。运行时通过写入器直接提交。

1. **选择类型。** 已有语义完全一致时用 `addon.use("worldscribe:block_break", 1)`。新语义用 `addon.define(key, revision, name)` 或包含标签和单位的 `TypeDef`。类型键须属于附属自己的命名空间。同键同修订号的历史定义必须一致，修改定义时递增修订号。
2. **绑定写入器。** 在 `addon.onReady` 回调中调用 `session.audit().bind(type)`，按 `session.server()` 分开保存。一个写入器绑定一个提交方、一种类型和一次服务器会话。主包的原版采集开关不控制附属对已注册类型的复用。
3. **提交草稿。** 用 `Draft.now()` 创建新事件，延迟提交时用 `Draft.at(occurredAt)` 按实际时间生成 UUIDv7。已有稳定操作号时用 `Draft.at(id, occurredAt)`。填写 `sourceMod`、已知角色和事实，调用 `writer.trySubmit(draft, observer)`。草稿由调用方单线程构建，提交时生成不可变快照。
4. **释放会话。** 在 `addon.onClosing` 移除该服务器的写入器和暂存状态。此时宿主已停止受理。不要把旧会话的写入器、延迟任务或查询游标带到另一存档。

### 如何组织事实

同一操作的多个目标用 `Draft.add` 放在一起。每条事实标明依据，状态变化用 `Fact.state`，数量用 `Fact.amount`，仅能确认动作发生时用 `Fact.occurrence`。

| 依据 | 使用条件 |
| --- | --- |
| `BEFORE_AFTER` | 对比实际前后值。状态的两端都必须已知。提交多项变更前剔除未变字段，混入同值状态会被拒绝 |
| `CONFIRMED` | 操作结果已经确认。`Occurrence` 只接受此依据 |
| `INTERFACE_RESULT` | 接口已实际处理的结果。用 `Measure.HANDLED` 表示处理量，接收为正，交付为负 |
| `OBSERVATION` | 用 `observationSince(start)` 给出不晚于事件时间的观察起点。整条事件均使用此依据，不能据此配对搬运 |

`Amount` 使用有符号整数，排除零与 `Long.MIN_VALUE`。已核实两端库存变化时，调用 `Draft.move(from, to, resource, unit, actual, fromSample, toSample)`，传入实际搬运的正数。主包生成两条配对的 `STOCK` 事实。不同资源、变体或单位分开记录。

合并多次已确认操作时，以末次操作为事件时间，调用 `draft.aggregateSince(firstInstant, operationCount)` 标注首次时间和次数。次数至少为 2，首次不得晚于末次，不能同时使用 `observationSince`。调用方负责分组和合计，核心不会自动合并附属的提交。主包的 `containerAggregationMs` 只控制[内置容器采集](docs/vanilla.md#连续存取如何合并)。

通过 `event.aggregation()` 读取 `startMillis()` 与 `operationCount()`。单次操作、旧记录或部分事实因权限不可见时返回 `null`。查询时间范围按末次操作判断。读取器只查询已提交的记录，直接调用 `find` 不会让主包提前结束合并窗口。

每条事件最多 256 条事实、64 个角色，扩展载荷最多 64 KiB。核心估算的整条事件上限为 256 KiB，同时受队列字节上限约束。具体规则见[校验实现](audit/src/main/java/cn/qwaecd/worldscribe/core/Validation.java)。

## 位置与解析失败

便捷设置入口自动定位。通用入口在游戏线程调用 `WorldScribeApi.capture(level, pos)`，将 `primary()` 用于目标，把 `worldSample()` 交给 `Fact.withWorldSample` 或 `Draft.move`。移除方块可能使定位失效时，先取来源快照，确认成功后再提交。任一必要格位抛出 `BlockLocation.Unresolved` 时放弃整次提交。

实时查点用 `WorldScribeApi.position`，不计算事发样本。`WorldScribeApi.world` 直接构造世界格，只适用于已经确认的世界坐标。

空间附属在构造期用自己的方案键调用 `addon.registerResolver(scheme, resolver)`。解析器只检查当前可用的归属信息，避免为查点加载区块。

| `BlockResolver` 返回值 | 宿主行为 |
| --- | --- |
| `NotApplicable.INSTANCE` | 该方案确定不适用。全部方案均不适用时采用普通世界格 |
| `Local(instance, cell, projection)` | 采用稳定实例和局部整数格。仅开启采样的写入会同步调用可选投影。投影失败保留主格位 |
| `Unresolved(reason)` | 无法确认归属。解析异常、多个方案同时认领也会拒绝定位 |

配置的 `requiredResolvers` 缺失时，全服实时方块定位暂停，避免遗漏定位附属后把存储格误记成地面。历史局部格仍可直接查询。

## 受理与提交结果

`Admission` 是同步结果。只有 `Accepted(key)` 表示进入内存队列。`Unchanged` 没有产生变化，`Rejected(reason)` 表示未受理，原因见 [Admission](audit/src/main/java/cn/qwaecd/worldscribe/api/Admission.java)。过载不会自动补写。只有已受理事件才可能收到后台回执，回调中不要直接访问游戏对象。

| `CommitResult` | 含义 |
| --- | --- |
| `COMMITTED` | 新事件已提交 |
| `ALREADY_COMMITTED` | 相同键和内容已经存在，没有新增记录 |
| `CONFLICT` | 相同键对应不同内容，原记录保留 |
| `FAILED` | 写入失败 |
| `UNKNOWN` | 无法确认最终结果，先按原键核对历史 |

`Draft.now()` 用同一毫秒时间生成事件时间和 UUIDv7，让新键在索引中更集中。重试时复用原键、时间和内容。重新调用 `now()` 会得到新的事件，核心无法把两次独立观察自动合并。

## 查询历史

普通附属会话默认只写，传入 `Access.full()` 不能自行取得读取权限。管理命令在游戏线程用真实的 `CommandSourceStack` 调用 `WorldScribeApi.history(source)`。主包检查控制台或在线玩家权限，并限制可读维度。

- `WorldScribeApi.mayDiscover(source)` 只用于命令树可见性。登录同步命令树时，玩家可能尚未进入在线名单。读取历史仍须调用 `history(source)`。
- 通过独立网络包处理方块操作的附属可在服务端应用设置前检查 `WorldScribeApi.isInspecting(player)`。查点时应中止对应写入并同步真实状态，避免客户端预测与服务端状态不一致。
- 用 `history.reader().find(query)` 异步读取一页，用 `get(eventKey)` 读取单条。结果返回后切回游戏线程，展示前再次检查 `history.stillAuthorized(source)`，防止停服、离线或撤权后泄露结果。
- [Query](audit/src/main/java/cn/qwaecd/worldscribe/api/Query.java) 从 `all()`、`at(position)` 或 `incidentAt(worldCell)` 开始，可按角色、资源、方向、类型、来源等筛选。`objectKind("block")` 要求命中的同一条事实以方块为目标。`typeGroup(keys, false)` 限定类型集合，传 `true` 则排除集合，集合可含 1 到 256 个完整类型键。两者均在分页前生效。时间范围包含起点、排除终点，单位为 UTC 毫秒。API 默认每页 20 条，上限 100 条。[管理命令](docs/README.md)另有限制。
- `EventView.matchedFactOrdinals()` 是可见事实中命中筛选的下标，从零开始。还有下一页时，用原查询的 `after(page.next())` 续查。改变条件、授权范围或会话后从首屏开始。
- 限定维度时，展开结果也会过滤不可见的事实和角色，隐藏关联 ID 和父事件键。命令来源取得的读取器不返回私有载荷。
