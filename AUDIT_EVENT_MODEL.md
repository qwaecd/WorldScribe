# WorldScribe 审计事件模型设计建议

**评审稿 · 2026-12-25**　面向 MC 1.21.1 / NeoForge 自服运维。依据[立项简报](AUDIT_PROJECT_BRIEF.md)，首要目标是查清玩家对方块的操作，让服主能在独立附属中快速补上一个新方块。公开发布另行评估。文中的接口为建议，Create 和航空学用于验证设计，不构成首发兼容清单。

**模型归属**。按[两模块架构](AUDIT_ARCHITECTURE.md)，事件值和纯 Java 契约在 `:audit` 的 `api` 包，校验和存储分别在同一子项目的 `core` 与 `storage.sqlite` 包。NeoForge 根项目负责平台 API、原版采集、快照转换和查点。目标模组行为与特殊空间解析由独立附属接入。

## 1. 从一次调速看管理员需要什么

> 09:10:11　玩家 P 把转速控制器的**目标转速**从 16 调至 64 RPM。
>
> 在地面，点这个格子就能查到。在已装配的飞船上，船从甲地飞到乙地并转向后，点船上同一格也应查到。若当时采集了世界位置，按甲地调查还能找到这次调速。

建议以**一次可独立确认的操作**作为记录、重试、展开和清理的单位。上例只产生一条事件和一条状态事实。两种查法指向同一条事实。它能证明玩家修改了设定，实际转速和后续事故原因还需其他证据。

| 决策 | 对本服的意义 |
|---|---|
| 普通方块沿用一个空间和一组整数坐标 | 世界就是一种空间。无空间附属的普通服沿用直接查点路径，无须保存船体字段 |
| 方块采集与空间解析分别扩展 | 方块附属解释谁改了哪一项，空间附属解释这个格子属于哪里。接入下一个方块可以复用两者 |
| 把事发世界格作为可选的调查线索 | 只在局部格需要按事发地反查时多存一行。船移动不写航迹，也不改历史 |
| 常用操作有便捷入口，通用契约仍能表达复杂操作 | 调速回调只需交玩家、方块及前后值。跨端搬运、无位置授权等仍可用多条事实和不同角色表达 |

第 3 节定义查点规则，第 4 节给附属作者最小示例，第 6、7 节给出存储选择、成本和验证结果。数量配对细节见附录 A。

### 哪些设计值得借用

| 参照 | 对 WorldScribe 的取舍 |
|---|---|
| CloudEvents 将事件身份限定到来源，允许重复投递沿用同一身份。[CloudEvents 1.0.2 事件标识](https://github.com/cloudevents/spec/blob/v1.0.2/cloudevents/spec.md#id) | 用 `(scope, producer, eventId)` 标识一条事件。额外检查同键内容冲突。无需引入网络传输协议 |
| OCEL 2.0 允许一次事件以不同关系关联多个对象。[JSON 示例](https://ocel-standard.org/specification/formats/json/) [SQLite 示例](https://ocel-standard.org/specification/formats/sqlite/) | 保留多对象和关系，给每条事实加上变化值。避免按业务类型动态建表 |
| W3C PROV 区分活动、参与者及其角色。Sponge 也将原因和具名上下文分开。[PROV-DM 第 5.3.3 节](https://www.w3.org/TR/prov-dm/#term-Association) [Sponge Event Causes](https://docs.spongepowered.org/stable/en/plugin/event/causes.html) | 设备、玩家和代理可以同时出现。只保留有依据的关系，不要求重建完整因果图 |
| CoreProtect 提供专门的破坏和放置入口，并提醒同一操作可能被重复采集。[CoreProtect API v13](https://docs.coreprotect.net/api/version/v13/) | 为常见操作提供便捷工厂，最终都生成同一契约下的数据。新增动词无需修改公共命令或增加核心枚举 |

这些是设计借鉴。下面的字段、统计约定和限制是针对本项目提出的选择。

**为什么不按每种操作写一个事件子类？** 子类适合留在采集器内部。如果把子类名和序列化对象直接存成历史，移除联动就可能失去解释它的代码。反过来，全部交给自由格式的键值表，核心也无法判断两个数量能否相加。建议 Java 21 用普通值类型表达事件，业务类型用注册键，事实和空间用小型 `sealed interface`。扩展在提交前把自己的类转换成这些值。

## 2. 可以先定下来的契约

下图用 `?` 表示可选，`[]` 表示有序列表。它表达逻辑数据，具体 Java 签名和磁盘编码可以独立调整。

```text
TypeDef    = key + revision + fallbackName + tags[] + 可选的字段约束与显示单位
Event      = Header + Role[] + Fact[1..N] + Payload?
Header     = (scope, producer, eventId) + (typeKey, revision) + sourceMod?
           + occurredAt + correlationId? + parentEventKey? + observationWindow?
Role       = roleKey + who:Ref + evidence + relatedTo:Ref?
Ref        = kind + id? + model? + position?   // id 和 position 至少有一个
Position   = Space + x + y + z
Space      = World(dimension) | Local(dimension, scheme, instance)
Fact       = Target + basis + (State | Amount | Occurrence) + worldSample?
worldSample = World(dimension) + x + y + z    // 仅局部目标可选
Target     = object:Ref + facet + subject:Ref? + part?
State      = before + after
Resource   = kind + key + variant
Amount     = Resource + unit + signedDelta + measure + movementNo?
Occurrence = 该目标参与了类型所述的行为
Payload    = codec + version + boundedBytes
```

### 2.1 业务词汇开放，公共事实保持少而稳定

| 事实 | 何时用 | 数值和约束 |
|---|---|---|
| `State` 状态变更 | 方块被替换、权限变化、设备切换配方、网络建立连接 | 一个目标的某项属性从哪个值变到哪个值。前后均已知且相等时不记变更 |
| `Amount` 数量变化 | 物品、流体、能量、积分、接口收发 | 有符号非零整数，带资源、单位和计量口径。对同一目标的不同资源分行 |
| `Occurrence` 行为发生 | 已打开终端、已登录、已执行一次查询 | 操作本身值得审计，但没有能断言的状态变化。保留目标和业务含义，不虚构 `delta=0` |

- **类型说明“做了什么”**。`worldscribe:block_break` 与 `example:member_changed` 都可使用 `State`。核心允许外部注册命名空间键，标签只供分类。一个模组能复用内置类型，也能声明结构相同但语义不同的新类型。
- **目标说明“谁的哪一项”**。`object` 是被影响的对象，`facet` 是属性或接口，`subject` 指明这项关系涉及谁，`part` 可指槽位、面或频道。领地 C7 中成员 M 的建造权属于同一条事实。批量改两名成员时各写一条，避免把 M 的后值错配给另一人。
- **对象身份和地点独立**。`kind`、`facet`、资源种类和附加角色都允许命名空间键。实例 ID 只在其声明范围和种类内比较。方块位置可以独立定位一次变化，非空间对象必须有可解释的标识。型号和坐标不足以证明拆机重装后还是原设备。无稳定 ID 时保留位置或会话内引用，并标明有效范围。
- **值有明确含义**。公共值限定为有界文本、键、布尔、整数、引用、位置或带格式的摘要。区分“不存在”“未知”和具体值。新增成员是 `ABSENT → guest`，前值未采到是 `UNKNOWN → guest`，后者还须有独立的变更依据。摘要只支持核对。敏感文本默认不进公开摘要。
- **业务字段和载荷有边界**。影响通用查找、归因、数量统计或卸载后基本解释的内容必须在公共字段。特有路线、配方调试细节等才放载荷。扩展私有对象、游戏对象、注册表引用和可变字节数组不能跨线程传给核心。列表做防御性复制，字节数据在边界取得独占副本。

### 2.2 分开回答“发生了什么”和“是谁做的”

`basis` 说明一条事实的依据，例如明确的完成回执、实际写入前后值、执行接口返回量或时间窗差值。每个 `Role` 另记直接证据或推断依据。没有证据的角色留空，展示为未知。**可以确认物品减少了，同时不知道谁拿走了它。** 默认的责任查询只匹配有直接证据的指定角色，推断结果单列。

| 角色 | 回答的问题 | 禁止自动推导的结论 |
|---|---|---|
| `initiator` | 谁发起了这次操作或有证据相连的任务 | 设备主人一定发起了这次操作 |
| `executor` | 谁实际执行 | 权限校验使用的玩家 UUID 就是手工操作者 |
| `owner` | 当时谁拥有该设备，`relatedTo` 指向设备 | 主人对所有后续操作都负有直接责任 |
| `proxy` 或扩展角色 | 经由哪个终端、代理或工具 | 中转设备等同于最终操作对象 |

`producer` 是提交记录的采集方，`sourceMod` 是被观测行为的来源，类型命名空间属于声明方。例如第三方联动替设备提交内置破坏类型，这三个名字可以完全不同。目标成员属于 `Target.subject`，不因被改权而出现在操作者统计中。

开关箱之间只看到了净差时，写带起止时间的独立观察记录，或按配置省略。观察可按对象检索，默认不参与操作数、搬运量或玩家责任统计。禁止与直接采集到的操作相加。模拟、权限探测、取消和零处理量默认不生成成功记录。若管理需求确实要审计一次拒绝，可另注册明确表示拒绝的行为类型。

首版建议从事实推导简报里的 `outcome`。带 `observationWindow` 的整条记录归为观察，禁止混入直接操作或配对。其余记录中，含状态或数量变化表示已有实际结果，只有 `Occurrence` 表示所述行为已发生。请求是否全部满足由业务类型解释。采集器报告的操作结果与数据库的受理、提交状态分别管理。

## 3. 普通世界和移动空间如何共用查点

### 3.1 一个格位，按需附一份事发位置

`Position` 的含义是**某个坐标系中的整数格位**。完整查点键为 `(scope, space, x, y, z)`。`scope` 来自事件头，每个目标都可有自己的 `space`。地面箱子和船上机器参与一次操作时，两条事实使用各自的坐标系。

| 目标 | 主格位 `Target.object.position` | 可选的 `Fact.worldSample` |
|---|---|---|
| 地面控制器 | `World(overworld) / (120,70,-8)` | 无。主格位本身已在世界中 |
| 船上控制器 | `Local(overworld, ws_sable:plot_center_v1, U) / (3,1,-2)` | 如已开启采集，记 `World(overworld) / (120,70,-8)` |
| 无坐标的领地成员 | 无。用领地 ID 及成员引用 | 无 |

上表用 `overworld` 和 `U` 简写完整维度键和子空间 UUID。`scheme` 是带命名空间、含坐标约定版本的键，`instance` 是在该约定下稳定的有界标识，同一存档、维度及约定内比较。使用新原点或新的轴定义时换约定版本。普通位置无需分配局部空间对象。没有位置的引用沿用 `id`，不造占位格。

- **查当前格位**。把服务端实际命中的方块解析成主格位，精确匹配。相同局部坐标的两艘船、船下的地面、接替停靠的船各有自己的历史。格位历史可能包含机器被拆换的过程，不能用它证明设备实例连续。
- **查事发地点**。管理员显式选择按世界地点调查，合并当时的地面目标和确有 `worldSample` 的局部目标，标明各自来源。船驶到乙地后，旧调速仍命中甲地。关闭采样或采样失败的历史只按主格位可查，界面提示覆盖范围，不能拿当前姿态补算过去。
- **查责任与统计**。样本只修饰该事实的目标，不属于格位身份，不另算操作或变化，也不能把附近玩家、乘客、船主推为操作者。样本作为已采集证据随事件冻结，原样参与重试内容校验。

### 3.2 空间解析只在平台侧发生

写入和查点使用同一个服务端解析入口。输入是有来源的目标，例如已验证的 `Level + BlockPos`、方块实体或结构内命中信息。方块作者无需选空间附属。核心只接收不可变的 `Position` 和可选样本，不持有世界、姿态或附属回调。

空间附属在加载期声明它能处理的目标种类和 `scheme`，平台在会话就绪后按输入种类分派。建议只暴露一个同步方法 `resolve(target, wantWorldSample)`，返回「不适用」「已解析的局部格位及可选样本」「无法解析及原因」三种结果。把「不适用」与「无法解析」分开能防止把内部格网误写为地面。平台负责普通世界的默认处理。

| 解析情况 | 平台处理 |
|---|---|
| 普通服没有注册解析器 | 已知世界方块直接取维度和格坐标。无需加载特殊模组类、遍历解析器或做投影 |
| 已注册，全部明确表示不适用 | 仅对可信的普通世界输入走上述路径。结构专用输入不得当作世界坐标 |
| 唯一解析器确认局部格位 | 取其局部主键。只有写入且启用事发地采集时才计算样本。主键可信、投影失败时保留事实并计数 |
| 命中专用空间却无法解析、解析器异常或多方冲突 | 返回 `UNRESOLVED` 并按来源计数。按格位提交的便捷入口拒绝整条，查点报无法定位，不把内部坐标当世界坐标。具有可靠业务 ID 的独立操作可按无位置契约另行采集 |

已知需要某解析器却缺失或版本不兼容时，启动诊断列出覆盖缺口，停用依赖它的采集路径。通用入口无法从任意三个整数识别未知模组的私有坐标。旧记录仍可按保存的空间键查询，卸载解析器后不承诺现场点选该空间。

**定位和确认可以发生在不同阶段。** 对原地调参，在最终生效时取格位即可。对破坏最后一个方块或拆卸结构，先在旧目标仍有效时冻结来源格位和当时的可选投影，操作成功后再提交。目的格以完成时的实际目标为准。失败丢弃候选快照，避免为查历史强制加载区块。

### 3.3 航空学的 Sable 适配示例

自服生产版 Sable **2.0.5** 在[存档中保存子空间 UUID](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/storage/serialization/SubLevelSerializer.java#L42-L57)，在[加载时恢复该身份](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/storage/serialization/SubLevelSerializer.java#L95-L175)。一个 UUID 只标识一个子空间的生命周期，一艘船可能涉及多个子空间。依赖、查点示例和验证范围见 [C2 定位设计](AUDIT_SABLE_COMPAT.md)。

1. **确定归属**。在服务端拿到实际方块存储格 `p`。先确认容器可用，再用 [`grid.inBounds(p)` 和 `grid.getPlot(new ChunkPos(p))`](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/api/sublevel/SubLevelContainer.java#L330-L379)区分普通世界和子空间，并按 [UUID 回查](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/api/sublevel/SubLevelContainer.java#L523-L530)。格网内缺少有效归属时标为未解析。现场 `at` 同样需要实际存储格，父世界投影点无法唯一反推出船上目标。
2. **固定格位**。`ws_sable:plot_center_v1` 取 `p - sub.getPlot().getCenterBlock()` 的三个整数，配合父维度和 `sub.getUniqueId()`。该[原点](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/sublevel/plot/LevelPlot.java#L123-L139)与船当前的世界位置、旋转和质心分离。[C2 实测](AUDIT_ACCEPTANCE.md#c2)在同版本主世界卸载重载及重启后原点稳定，升级版本或改变维度高度时需要复核。
3. **可选投影**。取格位时用服务端当时的[逻辑姿态](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/ActiveSableCompanion.java#L170-L205)变换**原存储格中心** `Vec3.atCenterOf(p)`，检查结果有效后各轴向下取整，得到父世界格。不要把减过原点的坐标再送入同一变换。结果只代表中心所在格，旋转后不保证覆盖整个方块。禁止异步读当前姿态、逐 tick 保存矩阵或仅因移动生成方块变更。
4. **处理边界**。[装配会分配新子空间并搬移方块](https://github.com/ryanhcode/sable/blob/6966d2928340de7631abcecf8549904b877df0a8/common/src/main/java/dev/ryanhcode/sable/api/SubLevelAssemblyHelper.java#L97-L139)。装配、拆卸、拆分和跨空间转移须有明确的来源与去向，才把旧格和新格作为同一操作的关联目标。缺少映射时保留两段历史，不能按船名、近似位置或相邻时间拼接。装配内部搬移不重复计作玩家逐格破坏和放置。

Create 自身的[移动结构交互](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/contraptions/sync/ContraptionInteractionPacket.java#L19-L53)也会携带实体编号和 `localPos`。它要按自己的坐标约定解析。运行时实体编号不能直接充当跨重启的实例键。首版不需要在核心建模任意嵌套变换树、整船永久身份或跨装拆自动追踪。

## 4. 怎样给一个方块加审计

本节说明采集方需要确认哪些事实。完整的独立附属示例、声明与会话的关系、提交回执和授权查询见[对外事件 API 设计](AUDIT_EVENT_API.md)。

### 4.1 目标模组已经给了成功回调

附属在自己的工程里以已构建的 WorldScribe 主模组 JAR 为编译期依赖，按需引入目标模组。主包提供 `cn.qwaecd.worldscribe.api` 和 `cn.qwaecd.worldscribe.api.neoforge`，运行时由主模组提供唯一一份契约类。

**对已有前后值的玩家配置操作，作者声明一个字段，在确认成功后调用一次。** P5 的设置句柄由宿主按服务端会话绑定，见[可编译示例](examples/p5/p5_notes/NoteAudit.java)。下文的 `onApplied` 是假想的服务端回调，实际 Create 路径见下一节。

```java
// 加载期。附属的 producer 已由宿主绑定
var rpm = WorldScribeApi.attach(modBus, self).forMod("create")
    .intSetting("ws_create:target_speed", "目标转速", "RPM");

// onApplied 回调内。player 是直接操作的真实玩家，controller 是服务端目标方块实体
var result = rpm.changed(player, controller, before, after);
```

| 谁负责 | 具体工作 |
|---|---|
| 附属作者 | 找到能确认成功的回调，识别玩家与实际目标，读取同一属性的真实前后值。回调只给请求或右键动作时，不能直接使用这个入口 |
| 平台便捷入口 | 校验会话和逻辑服务端。值相同返回 `Admission.Unchanged`，跳过定位和入队。冻结玩家 UUID、方块注册键、目标格位、可选投影和时间。无方块实体时传同一操作的 `ServerLevel` 和 `BlockPos` |
| 核心 | 校验类型与事实、受理并持久化、通用查点、按玩家和动作筛选、展示历史。默认按来源统计拒绝原因，调用者不必再建队列或等待数据库 |

这里的 `intSetting` 展开为类型 `ws_create:target_speed@1`，同键用作 `facet`，公共标签为 `worldscribe:block_setting`。名称和单位随历史类型定义保存，明细保存前后值及值类型。不同语义使用不同键。直接玩家操作登记 `executor`，不把假玩家或物主自动登记为真实玩家。事件 ID 由入口生成，已有操作号时走通用入口 `Draft.at`。`changed` 返回未变化、明确拒绝或已受理，已受理可异步观察提交。

```text
类型    ws_create:target_speed@1    来源 create    生产者 ws_create
执行者  player/P（直接操作）
目标    block / create:rotation_speed_controller / Local(overworld, ws_sable:plot_center_v1, U) / (3,1,-2)
事实    State · ws_create:target_speed · 16 → 64 RPM · BEFORE_AFTER
选填    worldSample = World(overworld) / (120,70,-8)
```

换成地面方块时，上例只改变目标位置并省略样本。开关可复用同一调用方式传布尔值，模式切换可传稳定的模式键，避免持久化界面文案或枚举序号。卸载方块附属后仍能从历史类型定义和公共值显示玩家、方块、改动、单位与位置。**作者不需要写空间转换、事件头、SQL、序列化器、命令或渲染器。**

### 4.2 目标模组只有设置入口

自服生产版 Create `6.0.10-280` 的[配置包处理](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/networking/BlockEntityConfigurationPacket.java#L21-L39)会检查玩家和距离等条件。[数值设置分发](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/ValueSettingsPacket.java#L56-L71)还会筛选行为并区分短交互。[动力数值行为](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/kinetics/motor/KineticScrollValueBehaviour.java#L34-L45)按界面行决定正负，[底层写入](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/scrollValue/ScrollValueBehaviour.java#L106-L118)还会限幅和跳过相同值。收到的数字无法直接证明最后设定了多少。

建议由 **Create 附属**封装一次共用的数值设置采集。[C1 设计](AUDIT_CREATE_COMPAT.md)先在附属内部显式匹配两个字段。下例的 `settings.watch` 仅示意将来有复用需求时可提供的声明方式，现有 WorldScribe API 不提供这个方法。同一路径只由一处调用 `changed`。

```java
// 复用上面的字段声明 rpm。只选择要审计的行为实例
settings.watch(SpeedControllerBlockEntity.class, be -> be.targetSpeed, rpm);

// 第二种方块也走相同设置路径
var motor = registry.forMod("create")
    .intSetting("ws_create:motor_speed", "马达设定转速", "RPM");
settings.watch(CreativeMotorBlockEntity.class, be -> be.generatedSpeed, motor);
```

[转速控制器](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/kinetics/speedController/SpeedControllerBlockEntity.java#L60-L71)和[创造马达](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/kinetics/motor/CreativeMotorBlockEntity.java#L54-L63)都使用该行为。建议的共用采集步骤如下。

1. 在服务端找到实际将执行的 `setValueSettings`，按方块实体类型和行为实例匹配声明。用本次调用局部上下文保存玩家、目标和 `getValue()` 前值。排除打开界面、短交互、权限拒绝和未匹配行为。
2. 让原操作恰好执行一次。确认目标未换、写入最终生效后，读取同一行为的有符号后值并走 `changed`。发生异常、回滚或嵌套改写导致归因不清时，清理上下文并诊断。审计失败不得阻断或重放游戏动作。
3. 只承诺已验证的设置路径。此版的[剪贴板实际粘贴](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/ValueSettingsBehaviour.java#L66-L76)也调用 `setValueSettings`，而[计算机外设](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/compat/computercraft/implementation/peripherals/SpeedControllerPeripheral.java#L19-L22)直接写 `setValue`。后者不能归为玩家调速。局部 Mixin 仅放在对应附属中，验证版本和失效提示。

### 4.3 何时直接使用通用契约

1. **业务语义已存在**。例如机器确实破坏了方块，采集方申请使用内置 `worldscribe:block_break`，提交目标位置、真实前后值和执行者。保留自己的 `producer` 和 `sourceMod` 即可。
2. **业务语义全新**。注册自己的类型和版本，组合标准事实。`facet`、`subject`、`resource` 等由作者映射到公共结构，不要求核心反射模组类或运行扩展 SQL。显示名称、标签及最低限度的解释信息随版本保存。

下面用无坐标场景展示建议的第三方调用方式。它是接口草图。生产者、作用域和有效会话由宿主绑定，通用展示不依赖私有解码器。

```java
// 加载时由扩展声明，得到一个跨会话可引用的类型键
var memberChanged = registry.define("example:member_changed", 1, "成员权限变更");

// 服务器就绪时取得本次会话的写入口
var memberWriter = session.bind(memberChanged);

// 真实变更完成后，下面只有不可变值
var target = Target.of(claim("C7"), "claims:permission").subject(player("M"));
var event = Draft.at("edit-1", occurredAt)
    .sourceMod("claims")
    .executor(player("P"), DIRECT)
    .add(state(target, known("guest"), known("builder"), BEFORE_AFTER));
var admission = memberWriter.trySubmit(event);
```

即使卸载扩展，通用展示也应给出「成员权限变更 · C7 / M · guest → builder · 执行者 P · example:member_changed@1」。按受影响成员 M、领地 C7 或执行者 P 都可查，按“执行者 M”不命中。

**判断是否需要扩充核心**。先试复用类型，再试注册新类型并组合事实，最后考虑附加版本化载荷。如果现有表达会丢失关键事实，妨碍通用筛选、统计或卸载后的解释，再评审新的公共字段或事实结构。例如第三方首次引入一种气体，只需提供资源键、单位和数量。若要追踪一批气体被分给哪些接收者，还需有对应的流向证据。

### 4.4 加载、版本和权限

- **加载期**。优先试一次集中注册。扩展在 `InterModEnqueueEvent` 发送声明，宿主在 `InterModProcessEvent` 统一接收，按键检查命名空间、重复声明和版本后冻结。冲突项拒绝并列出双方，迟注册报错。加载事件可能并行。[NeoForge 1.21.1 事件与 IMC](https://docs.neoforged.net/docs/1.21.1/concepts/events/)
- **信任边界**。本地 FML 4.0.45 的 `InterModComms.sendTo` 存在显式指定发送者的重载。IMC 只用于发现，发送者文本不能作为授权凭证。宿主依据安装配置和加载信息绑定生产者，区分“定义该类型”和“获准使用该类型”。同 JVM 模组按可信代码部署，注册校验防止误用，不能沙箱隔离恶意模组。
- **运行期**。进程复用冻结的定义，每次服务器启动单独生成会话和写入口。打开存档并迁移完成后才允许受理。关闭时禁用旧句柄。纯 Java 契约不接触游戏类。根项目的原版采集和独立附属走相同的公开提交路径。提交权限不隐含读库、导出或查看私有载荷的权限。
- **演进**。分别管理接入 API、类型及载荷、数据库结构、游戏与模组快照版本。相同 `(typeKey, revision)` 的历史定义保留，语义发生根本变化时换键。卸载、版本过新或解码错误时保留原始数据，用已存公共字段只读展示。可选解码只在授权后按页执行，不进入写事务。

## 5. 采集侧必须证明什么

当前 [构建配置](gradle.properties) 为 MC 1.21.1、NeoForge 21.1.268、Parchment 2024.11.17，[工具链](build.gradle) 为 Java 21。[入口类](src/main/java/cn/qwaecd/worldscribe/WorldScribe.java) 与 [Mixin 配置](src/main/resources/worldscribe.mixins.json) 已接入原版破坏和放置，实测范围见 [P4 验收](AUDIT_ACCEPTANCE.md)。下表中其他模组仍是模型验证案例。

| 反例与证据 | 对任何采集器都适用的规则 |
|---|---|
| 本地 `ServerPlayerGameMode.java:250–303` 先触发破坏事件。创造模式丢弃 `removeBlock` 的结果，生存模式即使未移除也可走到 `return true`。已用 `javap` 对照开发 JAR。[上游补丁](https://github.com/neoforged/NeoForge/blob/1.21.1/patches/net/minecraft/server/level/ServerPlayerGameMode.java.patch) | 外层回调未取消或返回成功，证据仍可能不足。普通破坏先试在本次移除调用前后取得状态并核对移除结果。遇到嵌套替换或返回与状态矛盾时单独诊断 |
| 本地 `CommonHooks.java:594–670` 在放置事件取消时按逆序恢复方块快照，桶还有单独路径。[上游放置流程](https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/common/CommonHooks.java) | 先暂存本次调用的候选事实，通过最终取消与恢复分支后核对实际变化，再整组提交。避免下一 tick 才比较，防止同 tick 两次操作互相抵消 |
| 一种采矿机借所有者 UUID 做权限探测，随后还要检查容量和替换条件。其替换方法在部分路径忽略底层世界写入返回值。[Mekanism 探测](https://github.com/mekanism/Mekanism/blob/bc6b1f0458500a696efffc1cee165329140b7038/src/main/java/mekanism/common/tile/machine/TileEntityDigitalMiner.java#L559-L600) [后续处理](https://github.com/mekanism/Mekanism/blob/bc6b1f0458500a696efffc1cee165329140b7038/src/main/java/mekanism/common/tile/machine/TileEntityDigitalMiner.java#L498-L526) | 把代理身份、物主和实际执行者分开。权限探测不记破坏。确认方块变化也不自动证明掉落物全部入库 |
| `IItemHandler.insertItem` 返回余量，`MEStorage.insert` 返回处理量，两者均可模拟。[NeoForge 接口](https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/items/IItemHandler.java#L40-L66) [AE2 接口](https://github.com/AppliedEnergistics/Applied-Energistics-2/blob/67d2a9b081e1b464da8431fbfd48b11a7a36eb92/src/main/java/appeng/api/storage/MEStorage.java#L66-L88) | 适配器先排除模拟和拒绝，再把“请求 64，余 52”与“请求 64，处理 12”统一成处理 12。返回值越界时诊断，不能自动修正成成功 |
| AE2 创造元件可对配置过的资源返回全部请求量，展示的存量仍为固定值。网络还可能把一次操作分发到多个库存。[创造元件](https://github.com/AppliedEnergistics/Applied-Energistics-2/blob/67d2a9b081e1b464da8431fbfd48b11a7a36eb92/src/main/java/appeng/me/cells/CreativeCellInventory.java#L47-L63) [网络分发](https://github.com/AppliedEnergistics/Applied-Energistics-2/blob/67d2a9b081e1b464da8431fbfd48b11a7a36eb92/src/main/java/appeng/me/storage/NetworkStorage.java#L93-L143) | 接口回执可以证明 `HANDLED`，不足以自动证明 `STOCK`。网络汇总和底层分项不能重复入账 |

以上本地行号来自 `build/moddev/artifacts/neoforge-21.1.268-sources.jar`。上游链接用于交叉核对，分支行号可能随更新变化。

### 5.1 用完成点划定边界

| 情形 | 如何记录 |
|---|---|
| 一次放置生成上下两格，或一次配方同时扣料和产出 | 一个事件，多条有序事实。每个坐标或资源都能命中该事件 |
| 传送实体 | `State(entity, position, oldPos, newPos)`。若需要按出发地和目的地查找，为两个位置建带方向的索引项，实体移动只计一次 |
| 启动任务后机器独立工作一千次 | 各次完成后独立提交，携带相同的、有命名范围的 `correlationId`。确有直接触发证据时用完整的 `parentEventKey` 引用启动事件 |
| 一次批量操作只完成一部分 | 只记已经完成的部分，业务进度可另述。能独立完成的子操作可以分组，不能在队列拥塞时把一个不可分事件截成半条 |
| 只读访问、授权被撤回、无位置网络改名 | 分别使用 `Occurrence`、`State(builder → ABSENT)`、`State(旧名 → 新名)`。目标用业务 ID，不占用假坐标 |

`correlationId` 用于检索同一任务，既不参与去重，也不能证明因果关系或参与者身份。长任务不跨 tick 保持数据库事务。数据库可以批量提交多个完整事件，数据库回滚无法撤销已发生的游戏操作。

### 5.2 重试和重复观察要分开处理

1. **重试**。平台分配稳定的存档范围 `scope`，从副本分叉的独立世界要换范围。事件 ID 优先用来源提供的稳定操作号，否则首次采集时生成一次并随重试保留。相同范围、生产者和 ID 只允许一个结果。比较版本化、确定编码的业务内容，包括原始发生时间、有序事实和载荷，排除受理时间、重试次数与数据库序号。同内容返回原结果，异内容报冲突。删除历史后的幂等期限取决于是否另留键记录。
2. **重叠采集**。为同一路径指定一个主记录方。若外层知道整个操作、内层才知道各端变化，可在本次调用范围传递上下文，由内层贡献事实，外层关闭时统一提交。上下文按嵌套调用入栈并确保异常退出时清理。跨线程或跨 tick 必须显式传标识。无法可靠关联时只开启一种重叠来源，保留覆盖缺口说明。
3. **独立操作**。同一 tick、玩家、位置、物品和数量完全一致也可以发生两次。禁止按这些字段做时间窗去重。不同生产者各自生成随机 ID 也无法消除交叉观察。

## 6. 核心怎样保存和查询

`:audit` 内部由 `core` 决定组批、事务边界、幂等和查询规则，由 `storage.sqlite` 通过核心定义的接口执行事务和查询。两者同属一个编译模块。根项目启动时组装它们，命令和附属只使用授权的公开入口。

### 6.1 让位置索引直接支持两种空间

**建议把原来的维度键推广为空间键，主表只留一组坐标。** 在 SQLite 里用目录把可读键映射成本库整数。这样同一子空间内的每次操作只引用一个 `space_id`，无须重复写 UUID，也无须给每条普通事实预留另一组坐标。空间解析器的输出是公共字段，不塞入私有载荷。下表是通用布局，按业务增加类型无需改表。

| 逻辑表 | 关键内容与访问路径 |
|---|---|
| `type_history` | 主键 `(typeKey, revision)`，定义方、降级显示名、标签、字段格式和显示单位。当前可写类型与历史可读类型分开 |
| `event` | 存储实现分配 `seq`，唯一约束 `(scope, producer, eventId)`。含类型版本、来源、发生时间、关联信息和可选载荷。按需加类型、来源及任务索引 |
| `role` | `(seq, ordinal)` 对应角色、对象、证据和关系。按范围、角色、对象种类和 ID 查找。设备型号和实例分列 |
| `space` | `id INTEGER PRIMARY KEY`，唯一键 `(scope, dimension, scheme, instance)`，四项非空。普通世界用保留约定 `worldscribe:world` 和空实例，局部空间必须有非空实例。一个维度或一个局部空间只登记一次 |
| `fact` | 主键 `(seq, ordinal)`，含目标、属性、关联对象、依据和公共值。`(space_id,x,y,z)` 全空或全有。对受影响目标建一个位置索引，冗余 `scope` 和 `occurred_ms` 供分页 |
| `world_sample` | 可选的事发世界格。主键并外键 `(seq, ordinal) → fact`，随事实删除。只给实际取得样本的局部目标写一行，含 `scope, world_id, x, y, z, occurred_ms`，按这组字段及 `seq` 建索引。`world_id` 必须是同范围、同父维度的普通世界空间 |

- **默认成本**。建议 `recordWorldSample` 默认关闭。船上查点只需主格位。需要按事发地调查时打开，开关只影响后续局部目标。普通目标不做投影、不生成样本对象或样本行。无位置目标不进位置索引。初版保留空样本表和索引，避免按安装组合维护不同表结构。成本见第 7 节。
- **写入和重试**。由后台写入器在同一事务中解析或新增目录项，检查范围、坐标完整性与样本归属，连同事件、角色、事实和样本一次提交。目录缓存有界，提交后才发布新增映射。格位比较、幂等内容和导出用逻辑空间键，不能使用数据库内部 ID。按事件清理时删除对应样本，仍被历史引用的目录项不得回收。
- **读取和演进**。精确查点先把逻辑键查成 ID，查不到直接返回空，查询不创建目录项。展开一页时批量解出空间与样本。卸载附属后以约定键、实例和整数格位降级显示。有旧数据时只把确认是世界格的维度映射为 `World`。旧的单坐标记录不能凭现在的船位补出局部身份或投影。

### 6.2 先取命中事件，再展开整组

默认按事件分页。坐标、资源和方向条件应命中**同一条事实**，避免 A 的位置与 B 的正数拼成「A 收到 12」。不同参与者条件各用一个 `EXISTS`，防止与事实联表后重复计数。查点默认限受影响目标，查机器位置或受影响成员用独立条件。

```sql
-- 示例为后续页，第一页省略最后一个游标条件
SELECT DISTINCT occurred_ms, seq
FROM fact
WHERE scope = ? AND space_id = ? AND x = ? AND y = ? AND z = ?
  AND seq <= ?
  AND (occurred_ms, seq) < (?, ?)
ORDER BY occurred_ms DESC, seq DESC
LIMIT ?;
```

对应位置索引可用 `(scope, space_id, x, y, z, occurred_ms DESC, seq DESC) WHERE space_id IS NOT NULL`。该语句同时服务地面和局部格位。首屏固定已提交序号上界，后续页沿用，避免后来补写的旧时间事件插入本次翻页。发生时间与采集时间可分开记录，`seq` 只表达持久化次序。保证已提交序号不重用，可先试 `INTEGER PRIMARY KEY AUTOINCREMENT`，允许有缺号。该分页不阻止保留期清理。展开时重新检查范围、权限和会话，不能因命中一端就自动暴露另一端的私有信息。[OpenTelemetry 时间语义](https://opentelemetry.io/docs/specs/otel/logs/data-model/) [SQLite 行值比较](https://sqlite.org/rowvalue.html#scrolling_window_queries) [序号规则](https://sqlite.org/autoinc.html)

**事发地查询**另走两个分支。一个查 `fact` 的普通世界主格位，另一个按 `world_sample(scope, world_id, x, y, z, occurred_ms DESC, seq DESC)` 查询。需要事实条件时用 `(seq, ordinal)` 回连，禁止只按 `seq` 跨行拼接。两边使用同一范围、权限、时间上界与游标，合并后按事件去重、排序、限页。命中的格位和样本只供标记命中原因，不再参与事实计数。查地面格位本身时不合并投影。

### 6.3 写入和耐久性

**写入边界**。逻辑服务端只做成功判定、取必要的不可变值和有界提交。先限制单条事实数、参与者数、字符串与载荷字节、嵌套深度、空间键和样本开销，再按事件数和估算字节限制全部未提交数据。超限或停服时整条拒绝并分类计数。建议一条后台写线程复用预编译语句，按条数、字节或最久等待时间先到者成批提交。只有事务成功后才异步确认，未知提交结果先按原键核实。清理同样整组进行。

**耐久性假设待确认**。建议先把 `Accepted` 定义为内存受理，进程崩溃可能丢失未提交部分。`Committed` 表示数据库已提交。过载时优先保护 tick，显式拒绝并告警。若任一类事件要求受理即抗崩溃，要另设持久化确认点。正式多连接试验可先用已修复 WAL-reset 问题的 SQLite 版本，在本地磁盘以 WAL 加 `synchronous=FULL` 为基线。WAL 无法保护内存队列。[SQLite WAL 与版本说明](https://sqlite.org/wal.html) [同步等级](https://sqlite.org/pragma.html#pragma_synchronous)

## 7. 成本、已做验证与验收

### 7.1 普通服和航空学服各多存多少

测试使用 Python 3.12.10 / SQLite 3.49.1，内存库，4 KiB 页，外键开启。每组 10 万条方块设置事实，每条一组格位，一个存档和一个维度。测量 `page_count × page_size`，包含目录、事实和位置索引，不含共同的事件头、参与者、类型目录及磁盘日志。每组建库三次，页数一致。**这是布局成本试验，不能用于预测整库大小、写入吞吐或 MSPT。**

- **普通基线**只支持单一维度键和一组坐标，维度也用整数目录，便于比较。零局部目标时占 13.4375 MiB。
- **加宽明细**保留世界格，每行再加可空的约定、实例和三列局部坐标，给局部目标建部分索引。SQLite 的 `NULL` 没有值正文，记录头仍有列的类型信息。[SQLite 记录格式](https://www.sqlite.org/fileformat.html#record_format)和[部分索引](https://sqlite.org/partialindex.html)。
- **空间目录**复用四列主格位，比较只记主格位和为所有局部目标采集世界格两种设置。后者与加宽明细提供相同的两种查法。只记主格位会失去按事发地反查移动目标的能力。

| 局部目标占比 | 独立局部空间数 | 加宽明细 MiB | 空间目录，仅主格位 MiB | 空间目录，含世界样本 MiB |
|---:|---:|---:|---:|---:|
| 0% | 0 | 14.059 | 13.445 | 13.445 |
| 1% | 20 | 14.172 | 13.426 | 13.492 |
| 10% | 20 | 15.668 | 13.457 | 14.109 |
| 100% | 20 | 30.059 | 13.316 | 19.871 |
| 10% | 10,000 | 15.668 | 15.352 | 16.004 |

**取舍**。普通服这次只比基线多 8 KiB，等于空样本表和索引的两个根页。加宽方案多 636 KiB。20 个局部空间、1 万个样本时，样本及其索引增加 684,032 字节，约 68 字节/样本。局部坐标数值、整数编码和索引页填充率会影响总量，不能把个别更小的结果解释为移动更省空间。

若每个局部空间只命中一次，最后一行表明目录和样本合计反而略大。建议先用共用目录，实际部署跟踪局部事实数、不同空间数、每个空间复用次数和样本查询次数。只需在船上查格子时关掉样本即可。一次性空间占多数时再比较更紧凑的实例编码和布局。保留历史的价值不足以支持默认存整船姿态或连续轨迹。

### 7.2 空间查询和方块接入示例

**SQLite 空间查询 17 项检查通过。** 合成数据覆盖移动前后同一格、同坐标的不同子空间、地面与投影重叠、同一事件多目标去重、缺少样本、跨范围隔离、带事实条件的事发地查询、样本随事实清理、孤立样本导致整组回滚和重新打开数据库后无解析器读取。

**Java 21 模拟接入 10 项检查通过。** 脚本直接提取第 4.1、4.2 节的 Java 片段并补齐生命周期方法。示例附属只依赖模拟桥接契约和模拟目标模组，先于测试宿主独立编译。检查了无解析器、值未变、假玩家、解析失败、移动、投影开关与失败、旧句柄、未命中行为和两个方块的实际生效值。试验只验证接口形状与模拟行为，未在游戏内运行 Create 或 Sable。

### 7.3 先前的独立编译、卸载和故障

在 Java 21.0.11 下将纯 Java 契约、实验宿主和虚构扩展分成三个 JAR。扩展编译路径只有契约 JAR 与 JDK。宿主用 Gson 2.10.1、SQLite JDBC 3.46.0.0、单连接和默认 DELETE 日志。第一个 JVM 写临时库，第二个 JVM 从类路径移除扩展后读同一个库。**写入侧 17 项、读取侧 17 项断言通过**。

这里的三个 JAR 用于在试验中隔离类路径。首版实际交付是包含 `:audit` 的主模组 JAR 和按需安装的独立附属，仍需单独验证这种打包方式。

| 检查 | 结果 |
|---|---|
| 新类型接入 | 同一写入器处理搬运、成员改权、终端访问、单端接收和配方加工五种类型，无按类型键分支 |
| 双端与计量 | 指定的一次搬运得到 1 条事件、2 条明细、12 件搬运量。第二次同时间的独立搬运另算，合计 24。单端接收和配方产出未混入 |
| 身份与筛选 | 双坐标命中同一 ID，同点配方只展示一次。设备所在位置不算目标，所有者不匹配发起者，跨存档和维度不串账 |
| 旧记录 | 无扩展时仍能查到无位置的 C7 / M、类型名称和 `guest → builder`，能查到只读访问 |
| 非正常路径 | 拒绝迟注册、超大测试载荷、配对缺一端。同键重试只保留一份，内容变化报冲突。触发器让第二条明细写入失败后，事件头、参与者和第一条明细都回滚 |

这个实验只验证数据表达和读写边界。测试用固定结构 JSON 比对内容，载荷上限 1,024 字节仅为触发拒绝。实验使用旧版普通位置，未覆盖上述方块便捷入口和空间解析。没有实现生产级编码、异步队列、权限、真实模组发现或完整字段校验。

### 7.4 查点为何需要明细或索引投影

单进程 Python 3.12.10 / SQLite 3.49.1 内存库，30,000 条事件，42,000 条事实。50% 单方块、30% 双端搬运、10% 同坐标两条配方事实、10% 无位置改权。每 20 个序号共用一个时间值。三种方案使用相同事件头和时间索引，目标查询只取最新 20 个不同事件的时间和序号，均与独立生成的期望结果一致。

| 存法 | 库页 MiB | 批量写入 ms | 热点 12,000 次命中 ms | 仅 1 次命中 ms | 无命中 ms |
|---|---:|---:|---:|---:|---:|
| A　事件表内 JSON 事实数组 | 8.89 | 68 | 0.111 | 53.45 | 52.67 |
| B　事件头与结构化事实明细 | 10.14 | 174 | 0.013 | 0.002 | 0.002 |
| C　A 加独立的位置索引表 | 13.53 | 140 | 0.011 | 0.002 | 0.002 |

- 预先构造各方案输入，写入计时不含 JSON 编码或对象准备。一次事务，轮换顺序跑三轮，每项查询预热一次后取五次中位数，再取三轮中位数。库页按 `page_count × page_size` 算。这里只比较事件和事实，未包含参与者、私有载荷、磁盘、JDBC 或游戏线程成本。
- A 用时间索引定位范围，再对候选行执行 `json_each`。热点可提前凑齐一页，稀疏坐标要检查大量历史。B 和 C 都命中覆盖位置索引。**证据支持为多目标建索引**。微秒级差异不足以排名 B 和 C，也不能据此估算服务器吞吐量。
- 优先 B，因为同一套明细还要支持对象、方向和数量查询。若将来主要读取整条事件、索引维度很少，并且真实写入成本超过预算，再考虑 C。单纯新增业务类型三者都无需改表，新增查询维度时，A 和 C 可能需要解码旧记录并回填索引。

另用第 6 节原样 SQL 验证分页。100 条目标事件，每页 7 条，多条事件时间相同，每条事件在同一位置有两条事实。第一页后再插入 5 条不同发生时间的事件，包含补写旧记录。后续页合并结果与首屏时的 100 条记录完全一致。将 A 设为铁锭减少、铜锭增加，B 为铁锭增加，查「A 铁锭增加」正确返回空。该试验在同一连接上交替读写，未测多连接竞争。

实验源码和运行记录位于本机 `temp/event-model/`，本次核对的 Create 和 Sable 源码位于 `temp/block-audit/`。这些目录按约定未纳入 Git。保留本机 JDK 21、Maven 缓存和已生成的开发类路径时，可从项目根目录复核。

```powershell
& .\temp\event-model\probe\run.ps1
python .\temp\event-model\layouts.py
python .\temp\event-model\paging.py
python .\temp\event-model\spaces.py
python .\temp\event-model\space_checks.py
python .\temp\event-model\block_probe.py
```

### 7.5 建议的实服验收顺序

| 场景 | 通过条件 |
|---|---|
| 普通 NeoForge 服，不装 Create 或空间附属 | 原版破坏和放置能按玩家、格位查到。取消、失败、创造与生存、同 tick 两次独立变化逐一核对。无缺类错误，无样本行，无局部解析调用 |
| 独立方块附属 | 以已构建的主模组 JAR 为编译依赖，在仓库外接入一个设置，再加第二种方块。仅使用公开包，记录找完成点、编写适配和回归测试的耗时。主模组 JAR、表结构和通用命令保持不变，普通方块接入无需安装航空学 |
| Create 共用路径 | 以调速为例，验证正负号、限幅、相同值、只打开界面、失败、其他行为、重复回调。每次确实生效只记一次，能区分玩家和自动化来源 |
| 加入空间附属 | 同一份方块附属在地面和船上工作。移动、旋转、负坐标、重启后仍查到原格，另一艘船、同位置的地面和新 UUID 不串账。开关样本分别验证。模拟冲突、未加载和投影失败并检查诊断 |
| 卸载与升级 | 分别移除方块附属和空间附属后重启，按历史键仍能读到操作者、类型、单位、变化和已保存位置。另测缺失目标依赖、旧会话句柄、注册冲突和版本变化 |
| 负载与故障 | 对比普通服、只记主格位、含世界样本。记录采集耗时、MSPT p99、队列积压、库页和 WAL 增长、查点延迟、拒绝与重试、停服排空和崩溃缺口 |

首轮先验证普通方块操作和独立附属。空间解析可以先用虚构提供方测试，再在目标整合包验证。上表中的真实模组用例用于决定相应联动能否发布，不要求首版实现全模组兼容。

## 附录 A　数量变化与搬运配对

> 分拣机 sorter-42 从 A 搬到 B **12 个铁锭**。设备归 P 所有，发起人未知。两处都能查到同一次操作。

这次搬运是一次操作、两条端点变化、12 件已确认搬运量。以下约束适用于主动使用数量事实的附属。普通方块设置只需第 4 节的状态变更入口。

### A.1 为什么给数量加一个口径

`Amount` 的身份包括资源种类、完整资源键、变体和单位。数量用有符号 64 位整数，拒绝零和无法安全取反的最小值，累加检查溢出。不同单位、不同物品组件或精度不明的变体分开统计。物品 ID 相同仍可能有不同组件。[NeoForge 1.21.1 数据组件](https://docs.neoforged.net/docs/1.21.1/items/datacomponents/)

| 口径 | 正负含义 | 证据能支持的结论 |
|---|---|---|
| `STOCK` | 正为库存增加，负为库存减少 | 已知存量的实际变化，例如有明确库存语义的成功回调或同一写入内的差值 |
| `HANDLED` | 正为接口接收，负为接口交付 | 在该接口实际处理了多少。虚空、创造源、代理路由都可能无法据此推算存量 |

同一端的同一次变化取证据能支持的最具体口径，避免为了填满两种统计而写两条。请求 64、只接收 12 时，实际量记 12。`requested=64` 可保留。库存变化和接口吞吐量分栏统计。

### A.2 搬运是两条事实之间有依据的关系

给作者一个 `move(from, to, resource, unit, actual)` 工厂。传一次正数，由工厂分配事件内的 `movementNo` 并生成两条数量事实。持久化前复核每个编号恰有两端，目标可区分，资源、变体和单位一致，数值相反。首版建议仅对**同一操作中、同一份资源、双方存量均有证据**的直达搬运配对。这一选择会保守地少算无法确认的流转，原始单端记录仍可查。

```text
事件 (save-7, example, job-734/2)    类型 example:transfer@1
执行 machine/sorter-42             所有 player/P → machine/sorter-42
事实 0    A.inventory    iron_ingot    STOCK    −12 item    movementNo=0
事实 1    B.inventory    iron_ingot    STOCK    +12 item    movementNo=0
私有数据  requested=64, route=blue
```

- **全局搬运量**按已验证的 `(eventKey, movementNo)` 只取正端一次，按资源与单位分组。查 A 的库存变化用 −12。问“涉及 A 的搬运量”则先找命中的配对编号，再取该对正端。按坐标过滤完直接求正数会把源端漏掉。
- **单端和不等量**。只能确认 B 接收了 12，写 B 的单端事实。A 扣 12、B 增 10 时，保留已知变化，不能凭差额认定损耗、退款或在途。若能证明其中 10 已送达，可以把 A 拆成 −10 配对和 −2 未配对，不能再额外写 −12。
- **转换和中转**。消耗铁锭产出铁板、消耗电力生成物品，都写多条未配对事实。多跳路径先选定观测边界。分别完成的 A→B、B→C 是两段搬运，按段统计会得到两次数量，不能据此宣称任务最终交付了两倍。
- **多个端点**。已证实从 A 分给 B 和 C 各 5、7，可在同一事件生成两对。若只知道一批来源和一批去向的净差，保留未配对明细，避免凭排序构造流向。
