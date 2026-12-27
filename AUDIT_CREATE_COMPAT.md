# WorldScribe · C1 机械动力审计附属设计

**C1 已实现 · 2026-12-26**　对应 [C1 至 C3 开发计划](AUDIT_DEVELOPMENT_PLAN.md) 和 P5 主包 `5b30dec`。Minecraft 1.21.1 的 Create 固定使用自服生产构件 **`6.0.10-280`**。转速控制器和创造马达已通过地面专服验收。[构建与安装](compat/create/README.md) · [MC-Test 实测记录与边界](AUDIT_ACCEPTANCE.md#c1)

C3 后的实现范围见 [Create 操作审计](compat/create/README.md) 和[操作清单](AUDIT_OPERATIONS.md)。下文记录 C1 的初始取舍和调速验收依据。

## 1. 先接哪些操作

从服主排障出发，优先回答 **谁改了这台机器的哪个设置，原值和新值各是多少**。排序还考虑能否证明操作成功，以及第二个方块能否复用同一入口。只有前两行属于这次 C1。

| 顺序 | 操作与调查价值 | 怎样证明成功 |
|---|---|---|
| C1 第一项 | 转速控制器调速，包括改方向。停机时也能追查谁改了目标值 | 读 `targetSpeed` 的有符号前后值，覆盖调速界面和剪贴板粘贴 |
| C1 第二项 | 创造马达调速。用第二个真实方块衡量接入成本 | 复用同一个采集点，增加 `generatedSpeed` 匹配和一种事件类型，验证朝向不会颠倒记录 |
| 下一项首选 | 潜行扳手拆卸。玩家能把机器直接收走，现有普通挖掘采集有缺口 | 先只覆盖能确认移除的单格。移除前取位置和状态，返回后看原格实值，取消时零条 |
| 随后 | 无线红石信号终端切换收发、改频率。追查机器被远程控制或失联 | 先比较 `RECEIVER`，再做有序的两个频率槽。忽略日常 `POWERED` 变化 |
| 同类设置扩展 | 风车轴承方向、动力轴承移动模式、动力臂输出选择 | 用 `keySetting` 保存稳定语义键。共用选项设置路径，分别匹配字段，避免保存枚举序号 |
| 依自服用途提前 | 仓储发报机锁定或解锁物流网络。调查谁改了共享网络的访问限制 | 权限通过后比较同一网络的 `locked`，同时保存网络 UUID 和操作终端位置 |
| 暂缓 | 过滤条件与数量、成组隧道或底盘修改、结构装拆、机械手和钻头自动作业 | 分别涉及多字段、多目标、跨 tick 完成或机器归因。先确定一次操作的范围和证据，再评估写入量 |

### 后续操作为何需要不同的采集点

- **拆卸**。[扳手分发](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/equipment/wrench/WrenchItem.java#L45-L82)有方块自定义处理和标签回退两条路。[默认拆卸](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/equipment/wrench/IWrenchable.java#L48-L72)即使破坏事件被取消也可能返回 `SUCCESS`，实际移除直接调用 `Level.destroyBlock`，可绕过主包的玩家挖掘路径。构造时用 `addon.use("worldscribe:block_break", 1)` 申请复用破坏类型，在 `onReady` 中绑定本次会话的写入口。实际拆卸前用 `WorldScribeApi.capture` 保存原格位，确认移除后通过该入口提交 `sourceMod=create` 的破坏事实。`recordBlocks` 固定来源为 `minecraft`，`BlockSetting.changed` 则要求目标仍然存在。自定义分支要逐个排除与主包重复采集。[主包现有入口](src/main/java/cn/qwaecd/worldscribe/api/neoforge/WorldScribeApi.java)
- **无线红石**。[潜行与扳手](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/redstone/link/RedstoneLinkBlock.java#L157-L186)都能切换模式，`toggleMode` 本身没有玩家参数。应从外层交互取得玩家。改频率在 [LinkHandler](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/redstone/link/LinkHandler.java#L29-L74) 中分别命中两个槽位，比较整次交互前后的有序频率对。按[网络相等规则](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/redstone/link/RedstoneLinkNetworkHandler.java#L28-L64)保留物品 ID、染色和空槽，不复制整栈数据。
- **方向与模式**。[风车轴承](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/contraptions/bearing/WindmillBearingBlockEntity.java#L103-L109)会移除父类的移动模式并改挂方向行为，按父类全匹配容易误报。[动力臂](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/kinetics/mechanicalArm/ArmBlockEntity.java#L114-L120)也使用 [ScrollOptionBehaviour](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/scrollValue/ScrollOptionBehaviour.java#L17-L29)。可显式映射 `get()` 返回的选项，另验设置调用路径。
- **物流和批量操作**。[网络锁](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/logistics/stockTicker/StockKeeperLockPacket.java#L34-L42)的作用对象由 `freqId` 标识，只记录方块会漏掉受影响的网络。[批量滚动](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/scrollValue/BulkScrollValueBehaviour.java#L22-L39)和[过滤器](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/filtering/FilteringBehaviour.java#L155-L181)需要先确定全部变化。若一次操作同时改了多项，使用通用事件的多条事实一起提交。

## 2. 两个调速方块共用一个入口

在此版 Create 源码中，直接创建 `KineticScrollValueBehaviour` 的正好是下列两个方块。它们默认都是 16 RPM，控制器的上下限来自 [`kinetics.maxRotationSpeed`](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/infrastructure/config/CKinetics.java#L14)，默认 256。创造马达的上限固定为 256。

| 方块与行为实例 | 记录的字段 | WorldScribe 类型 |
|---|---|---|
| [`create:rotation_speed_controller`](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/kinetics/speedController/SpeedControllerBlockEntity.java#L60-L84) | `targetSpeed.getValue()`，目标转速 | `ws_create:target_speed@1` |
| [`create:creative_motor`](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/kinetics/motor/CreativeMotorBlockEntity.java#L54-L78) | `generatedSpeed.getValue()`，马达设定转速 | `ws_create:motor_speed@1` |

**一条记录能证明的范围是目标设定发生了变化。** 实际动力网络的转速可能为零，马达的 `getGeneratedSpeed()` 还会按朝向换算。两者都不能代替表中的字段。

| 操作 | 生产版的服务端路径 | C1 处理 |
|---|---|---|
| 界面确认 | [配置包](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/networking/BlockEntityConfigurationPacket.java#L21-L39)验证玩家、区块和距离，[设置分发](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/ValueSettingsPacket.java#L56-L71)按行为 ID 调用 `setValueSettings`。短交互走 `onShortInteract` | 只有实际调速才提交 |
| 剪贴板 | [右键复制、左键粘贴](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/equipment/clipboard/ClipboardValueSettingsHandler.java#L145-L168)。[行为分发](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/equipment/clipboard/ClipboardValueSettingsHandler.java#L240-L262)传入模拟标志，[真实粘贴](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/ValueSettingsBehaviour.java#L57-L76)同样调用 `setValueSettings`，不经过设置包 | 复用调速入口。复制、模拟和同值粘贴均零条 |
| 计算机调速 | [控制器外设](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/compat/computercraft/implementation/peripherals/SpeedControllerPeripheral.java#L19-L22)和[马达外设](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/compat/computercraft/implementation/peripherals/CreativeMotorPeripheral.java#L19-L22)直接调用 `setValue` | 不登记为真人。需要机器审计时单独给外设建模 |
| 机械手、加载存档、动力网络更新 | [机械手假玩家](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/kinetics/deployer/DeployerFakePlayer.java#L104-L106)的 UUID 可能是物主的。[存档读取](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/scrollValue/ScrollValueBehaviour.java#L69-L73)可直接恢复字段 | 排除假玩家，不从 UUID 推测操作者，不监听每 tick 的转速变化 |

[动力设置方法](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/kinetics/motor/KineticScrollValueBehaviour.java#L24-L45)把请求幅值至少取 1，第 0 行取负，随后[底层设置方法](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/scrollValue/ScrollValueBehaviour.java#L106-L118)限幅、跳过同值、执行回调并同步。若控制器上限为 64，玩家在负方向选 128，旧值为 16，应该查到 **16 → −64 RPM**。再次发出相同请求时实际值未变，新增零条。

## 3. 附属内部怎么接

**建议只在 `compat/create/` 内增加一个 Mixin 和两条字段匹配规则。** 此版的 [BlockEntityBehaviourEvent](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/api/event/BlockEntityBehaviourEvent.java#L14-L26)用于安装行为，不能证明玩家刚刚修改了设置。[`withCallback`](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/foundation/blockEntity/behaviour/scrollValue/ScrollValueBehaviour.java#L80-L83)会替换原回调，可能破坏动力更新。只拦设置包会漏掉剪贴板，只拦底层 `setValue` 又没有玩家参数。

1. **声明**。附属 ID 用 `ws_create`。构造时只调用一次 [`WorldScribeApi.attach(modBus, self)`](src/main/java/cn/qwaecd/worldscribe/api/neoforge/WorldScribeApi.java)，通过 [`forMod("create")`](src/main/java/cn/qwaecd/worldscribe/api/neoforge/AuditAddon.java) 分别声明两个 `intSetting`，名称为「目标转速」「马达设定转速」，单位均为 `RPM`。用表中的键声明，版本 1 由宿主添加。跨存档只保存设置句柄，默认使用只写权限。
2. **定位调用**。用 [MixinExtras `@WrapMethod`](https://github.com/LlamaLad7/MixinExtras/wiki/WrapMethod) 包围 `KineticScrollValueBehaviour.setValueSettings(Player, ValueSettingsBehaviour.ValueSettings, boolean)`。固定该签名，目标为 Create 自有方法，使用 `remap=false`、`require=1`、`allow=1`。附属启动测试要能发现零命中和签名变化。不要再从网络包或剪贴板提交同一结果。
3. **匹配与取值**。只在服务端游戏线程处理在线真人，排除 `FakePlayer`，核实玩家与方块同世界。检查方块 ID、方块实体类型、`be.getBehaviour(ScrollValueBehaviour.TYPE)` 和对应字段都指向预期目标。用本次调用的局部变量保存原实体、行为实例及 `getValue()`，其余情况原样放行。
4. **完成与提交**。原方法恰好执行一次。正常返回后复查原实体与行为仍在原处，再读同一字段的 `getValue()`。值变化时只调用一次 [`setting.changed(player, be, before, after)`](src/main/java/cn/qwaecd/worldscribe/api/neoforge/BlockSetting.java)。主包负责位置解析、玩家身份复查、事件构造和异步入队。`producer=ws_create`、`sourceMod=create`、`tag=worldscribe:block_setting`，`facet` 使用对应的设置键， 保存一条前后值事实。[当前实现](src/main/java/cn/qwaecd/worldscribe/bridge/Declarations.java)
5. **异常与重复**。原方法抛错时保留原异常，不提交成功。审计自身失败只计数并限频告警，不能吞掉游戏异常、阻断或重放操作。同一行为实例在栈内重入且无法区分责任时，内外都放弃归因并诊断，在 `finally` 中清理调用状态。不同目标及同 tick 的两次独立改值分别记录。每次 `changed` 都可能生成新 UUID，不能依靠数据库或时间窗口去重。
6. **受理与持久化**。`Unchanged` 无新增，`Rejected` 按原因统计并保留缺口，`Accepted` 表示已在内存受理。进服验收要等提交排空再查历史。若需要单条回执，可在复查实体后改用带 `level, pos, receipt` 的重载。

**归因边界**。这一入口能观察带在线玩家的调速结果，不能区分界面、剪贴板和第三方借用真实玩家对象的直接调用。C1 不写入未经证明的触发渠道。若生产整合包发现第三方代调，改为只包围设置包和真实粘贴两处已验证的调用点，共用前后值比较逻辑，并撤掉通用方法上的提交。任何外层延迟回滚也需要单独核实。

新增同路径方块只增加设置声明、目标匹配和用例。`settings.watch` 仍是[接口设计示意](AUDIT_EVENT_API.md)，暂不发布额外注册接口。附属只引用 `cn.qwaecd.worldscribe.api` 与 `.api.neoforge` 下的公开契约，不引用 `bridge`、`bootstrap`、`core` 或存储实现。

## 4. 构建和安装边界

沿用[两模块架构](AUDIT_ARCHITECTURE.md)。附属可以同仓维护，自带 `settings.gradle`、`build.gradle`、`gradle.properties`、模组元数据和 Mixin 配置。根 [settings.gradle](settings.gradle) 仍只包含 `:audit`。附属用根 Wrapper 的 `-p compat/create` 单独构建，显式传入已构建的主包路径。无需 `includeBuild`、`project(':audit')` 或改主包运行配置。

| 构建或安装单元 | 必需依赖和职责 | 不引入的内容 |
|---|---|---|
| WorldScribe 主包 | 保持现有 NeoForge 根项目和 `:audit` | 无 Create、Sable、航空学依赖，连可选声明、仓库和 Mixin 也不加入 |
| C1 `compat-create` | 依赖 WorldScribe 和 Create。自己负责服务端操作确认与字段映射 | 无空间附属、Sable、Simulated、航空学和坐标换算 |
| C2 `compat-sable` | 依赖 WorldScribe 和 Sable。独立提供[移动空间定位](AUDIT_SABLE_COMPAT.md)，已通过[原版方块放置和破坏验收](AUDIT_ACCEPTANCE.md#c2) | 无 `compat-create` 或航空学依赖 |
| C3 联验环境 | 原样安装上述两个附属和目标整合包，由同一份主包组合行为与位置 | 无需第三个审计 JAR。只有新增航空学独有操作时再设计 `compat-aeronautics` |

### 生产版本和 Gradle 作用域

参考 `D:\forgeDev\modsmanager-1.21.1` 的 `gradle.properties` 与 `build.gradle` 选择模组构件。平台沿用 [WorldScribe 的版本](gradle.properties)，JDK 21、NeoForge 21.1.268、ModDevGradle 2.0.151。附属的 `create_version=6.0.10-280` 固定到构建号。该版本的完整包和 `slim` 包在 `neoforge.mods.toml` 中均声明 `6.0.10`。附属在自己的 TOML 里将 `worldscribe` 与 `create` 设为 `required`。建议把 Create 约束为 `[6.0.10]`。参考项目的 `create_version_range=[6.0.9,)` 放行了尚未核对 Mixin 签名的其他版本。部署清单再核对构件号和校验值，不能靠 TOML 区分同版本的不同构建。[官方构件](https://maven.createmod.net/com/simibubi/create/create-1.21.1/6.0.10-280/) [NeoForge 依赖声明](https://docs.neoforged.net/docs/1.21.1/gettingstarted/modfiles/)

| C1 依赖 | 编译 `compileOnly` | 独立开发运行 `localRuntime` |
|---|---|---|
| P5 的 `worldscribe-1.0.0.jar` | 是，文件依赖 | 是，同一份主包 |
| `com.simibubi.create:create-1.21.1:6.0.10-280:slim` | 是 | 是 |
| `net.createmod.ponder:ponder-neoforge:1.0.82+mc1.21.1` | 是，读取方块实体需要其父类型 | 是 |
| `com.tterrag.registrate:Registrate:MC1.21-1.3.0+67` | 当前签名不需要 | 是 |
| `dev.engine-room.flywheel:flywheel-neoforge-1.21.1:1.0.6` | 当前签名不需要渲染 API | 是 |

开发时在附属内显式让 `runtimeClasspath` 继承 `localRuntime`，上表的 Maven 模组逐项声明 `transitive=false`。专用测试源集也要接入该运行配置。附属按需添加 [Create Maven](https://maven.createmod.net/)、[IThundxr](https://maven.ithundxr.dev/snapshots) 和 [tTERrag](https://maven.tterrag.com/)。这些模组既不打入附属，也不作为传递依赖发布。无需额外内嵌 MixinExtras。NeoForge 21.1.268 的本机类路径已提供 MixinExtras 0.5.5。[Gradle 依赖作用域](https://docs.gradle.org/current/userguide/java_plugin.html) [ModDevGradle 打包说明](https://github.com/neoforged/ModDevGradle#jar-in-jar)

正式部署使用 **一个 Create 完整包**。核对其 `META-INF/jarjar/metadata.json` 可见它已经包含表中的 Ponder、Registrate 和 Flywheel。不要同时安装 `slim` 或重复安装这些开发依赖。审计附属只使用服务端逻辑。C1 实测两端安装 Create 和 P5 主包，仅专服安装 `ws_create`。

### 航空学只在 C3 联验环境加入

按参考项目，从 [RyanHCode Maven](https://maven.ryanhcode.dev/releases/) 取 `dev.ryanhcode.sable:sable-neoforge-1.21.1:2.0.5`、`dev.simulated_team.simulated:simulated-neoforge-1.21.1:1.3.1` 和 `dev.eriksonn.aeronautics:aeronautics-neoforge-1.21.1:1.3.1`。其中只有 Sable 提前供 C2 使用。以下结论来自这三份 JAR 的依赖声明和内嵌清单。

- 航空学要求 Create `[6.0.10,)`、Sable `[2.0.0,3.0.0)` 和 Simulated `[1.3.1,)`。C3 仍固定上面的生产版 Create。Offroad 不在必需依赖中。
- Sable 自身把 Create 列为客户端可选依赖。其完整包已内嵌 Companion 1.6.0、Rapier 2.0.5、Veil 4.3.2，开发时按实际用到的签名处理编译依赖，部署时不照搬参考项目单列的 Veil 版本。
- 船上调速仍交给 C1，C2 负责主格位和可选采样。没有空间模组时，沿用普通世界格，`recordWorldSample` 默认关闭。已启用移动空间的服应在部署检查中核对 `requiredResolvers`。[当前定位实现](src/main/java/cn/qwaecd/worldscribe/bridge/Locations.java)在必需解析器缺失时会拒绝全服实时方块定位，包括地面。若未声明必需解析器且无人认领，则会回落到普通世界格。
- 航空学 `HotAirBurnerValueBehaviour` 自行把档位乘以动态步长再限幅，可作为未来独立附属的候选。C1 不会把这类设置记成 RPM。Create 自身的[移动结构交互](https://github.com/Creators-of-Create/Create/blob/ac0c444d9828da3453ae8cc65338e8de063286fb/src/main/java/com/simibubi/create/content/contraptions/sync/ContraptionInteractionPacket.java#L20-L54)也另有局部位置，不能直接套用 Sable 身份。

## 5. 已有证据与验收清单

### 本次已核对

- 本机缓存的 [Create 6.0.10](https://github.com/Creators-of-Create/Create/releases/tag/mc1.21.1-6.0.10) 构件 `6.0.10-280` 指向源码提交 `ac0c444d9828da3453ae8cc65338e8de063286fb`。完整包 SHA-256 为 `192c7b0be13f523dcec9a7a2393bbc2614c3c9bd3edb1f7720a97bcd4f0b87a7`。两份包的两个方块实体、动力行为、滚动基类、设置包、设置接口、剪贴板处理器共 7 个类字节一致。该值用于对照本次研究的构件，尚未读取线上服务器文件。
- Gradle 9.2.1 和 JDK 21.0.11 下用独立工程离线编译签名。只有 Create `slim` 时读取方块行为缺少 `VirtualBlockEntity`，加 Ponder 后可编译两个字段、`@WrapMethod` 签名及 `changed` 调用。试验 JAR 仅含签名检查类与清单，生成的 POM 和 Gradle 两个发布变体均无模组依赖。本地试验在 `temp/c1-research/standalone/`，未进入项目构建。试验关闭了注解处理，未验证 Mixin 实际应用或游戏加载。
- 试验使用的 P5 主包 SHA-256 为 `fa8817e5a11f86c303c888067ae8c080736a2a0d7695b4810d41d049d3fce7f4`。P4 与 P5 都使用 `1.0.0`，仅靠版本号无法排除缺少附属 API 的旧包。内部联测固定这份主包，正式分发前为可支持的主包确定可区分的最低版本。

### C1 回归检查项

| 范围 | 操作与判据 |
|---|---|
| 单元测试 | 两个匹配分支、同类错误实例、无变化、两次连续修改、重入、原方法异常、目标被替换、受理拒绝。每种情况原操作只调用一次，异常后下一次操作正常 |
| 构建与加载 | 根构建无需目标仓库。检查附属 JAR、POM、Gradle 元数据及 Mixin 实际命中。生产版完整包加 P5 与附属，无 Sable、无航空学启动专服。缺少必需模组或版本错误时有清晰诊断 |
| 真人正例 | 普通在线玩家将控制器从 16 调至 64，再调至 −64，共查到两条。再对不同朝向的创造马达测试同样操作。右键复制后左键粘贴至不同值目标，仅目标新增一条，重复粘贴零条 |
| 限幅与重复 | 在单独测试配置中把控制器上限设为 64，再初始化方块并选择 128，按实值 64 记录。到达上限时继续调高零条。两次同 tick 独立改值保留两条，重复观察同次修改只留一条 |
| 负例与机器 | 仅打开且未改值、短交互、旁观者或距离检查失败、未匹配方块、假玩家、存档重载、直接 `setValue` 均无玩家调速记录。区分直接调用模拟和真实外设测试 |
| 历史核对 | 逐步比对服务端字段和玩家 UUID。等 `/worldscribe status` 显示 `pending=0`，检查提交增量、拒绝与失败数。用 `/worldscribe at <x> <y> <z> source=create tag=worldscribe:block_setting` 和 `/worldscribe show ws_create <事件ID>` 核实来源、类型、符号、单位和条数。卸载附属重启仍能读旧记录 |

两个方块的[字段匹配](compat/create/src/main/java/cn/qwaecd/worldscribe/create/CreateAudit.java)复用[同一采集流程](compat/create/src/main/java/cn/qwaecd/worldscribe/create/SpeedCapture.java)和[同一个 Mixin](compat/create/src/main/java/cn/qwaecd/worldscribe/create/mixin/KineticScrollValueBehaviourMixin.java)。第二个方块没有新增 Mixin、主包 API、表结构或查询命令。C2 已用原版方块验证 Sable 的移动、旋转、重启与事发地采样。[C3 船上调速](AUDIT_ACCEPTANCE.md#c3)沿用原 C1 和 C2 JAR，关闭和开启事发地采样均已通过。
