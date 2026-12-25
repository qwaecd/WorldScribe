# Minecraft 操作审计模组 · 立项与架构选型参考

面向项目维护者与附属作者。首发环境为 Minecraft Java 1.21.1、NeoForge 21.1.x、Java 21，当前开发基线为 NeoForge 21.1.268。调研基线为 2026-12-25。本文保留立项依据和验收标准，工程组织见[整体架构](AUDIT_ARCHITECTURE.md)。

## 1. 先读这一页

项目拟独立开发一个类似 CoreProtect、GriefLogger 的服务端审计模组。管理员需要查明**发生了什么、由谁或哪台设备执行、影响了哪些对象**。工业整合包中，一次玩家指令可能驱动机器连续操作数千次。系统既要避免拖慢服务器 tick，也要避免将权限探测、模拟插入或重复回调当成真实变化。

**首要验收目标是让第三方独立接入。** 开发者拿到已构建的 WorldScribe 主模组 JAR、示例和文档，就能在独立仓库编写一个联动模组。安装后，新记录进入同一个数据库，原有通用命令能查到。移除联动后，旧记录仍可读。联动作者无需修改、重新编译或向主模组注入代码。

| 决策状态 | 含义 |
|---|---|
| **已定架构** | 主工程只有两个编译模块，现有 NeoForge 根项目单向依赖纯 Java 子项目 `:audit`。模块内部按包分工，合为一个主模组 JAR 交付。兼容附属独立构建、独立发布、按需安装 |
| **已定约束** | 审计核心与平台隔离，核心决定事务边界。原版采集和独立附属通过相同的公开入口接入。高频操作对服务端性能的影响是首要评估项 |
| **建议起点** | 独立服务端、SQLite、记录与查询。首版先验证原版方块和独立附属，具体类型名、接口签名与生命周期细节仍是候选设计 |
| **尚待验证** | 主包与驱动打包、扩展发现、持久化格式、拥塞与崩溃时可接受的损失、性能预算、首批联动名单、旧库兼容范围 |
| **未承诺首发** | 独立 SDK、跨加载器发布、客户端功能、MySQL、Web 管理、任意模组状态回滚、与 GriefLogger 的命令和库表完全兼容 |

**接手时先核对环境。** 两模块拆分和普通服 P4 验证已完成，进度见[开发计划](AUDIT_DEVELOPMENT_PLAN.md)与[验收记录](AUDIT_ACCEPTANCE.md)。检查仓库中的依赖、映射、模组清单和已有设计决定。优先阅读第 3、4 节的模块职责与接入示例，再按第 7、8 节验证。若调研结论与锁定版本冲突，记录具体版本、复现方式和取舍。

## 2. 为什么值得独立立项

前期选型将首版编码成本权重调低，因为可安排多个 Agent 分担实现。长期成本主要来自每种模组的成功判定、行为归因、版本适配、交叉验证和旧数据演进。只优化 SQLite 并保留原有查点方式时，fork 仍有优势。若接入一种网络仓储就要同时改动作枚举、表结构、过滤器和命令，长期维护分支的收益会迅速下降。

### 可复用的调研结论

| 证据 | 对本项目的影响 |
|---|---|
| [GriefLogger 目标版本清单](https://api.modrinth.com/v2/project/grieflogger/version?loaders=%5B%22neoforge%22%5D&game_versions=%5B%221.21.1%22%5D) 在调研时累计约 4.16 万次下载，9.1.0 单版仅 288 次。统计未按服务器去重 | 适合作为功能与性能对照。项目普及度不足以证明单版在工业服上的稳定性 |
| [工单 #109](https://github.com/DAQEM/GriefLogger/issues/109) 报告数字采矿机触发严重卡顿，采样栈进入 SQLite 的语句准备。作者给出[修复提交](https://github.com/DAQEM/GriefLogger/commit/3c3879c429727deb1bd0c70b77aa0ef580cb0cf8) | 仅把事务提交放到后台仍可能拖慢 tick。检查采集、参数绑定、压缩、查询回调的完整链路 |
| 前期核验过 NeoForge [1.2.9](https://modrinth.com/mod/grieflogger/version/Rmp3tvQg)、[1.2.10](https://modrinth.com/mod/grieflogger/version/IrRNGJIR)、[9.1.0](https://modrinth.com/mod/grieflogger/version/EF9RXu6O) 发布包的哈希和关键字节码。旧两版先准备两条方块 SQL 再入队，9.1.0 改为入队后准备 | 比较时固定实际 JAR。旧两版同名 Git 标签指向其他 MC 版本。工单未给出确切版本，不能据此断言新版复现同一故障 |
| 9.1.0 的[队列](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/common/src/main/java/com/daqem/grieflogger/database/queue/Queue.java#L15-L41)无容量上限，每次取到空为止，[写入](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/common/src/main/java/com/daqem/grieflogger/database/Database.java#L136-L171)共用连接锁，失败回滚后未见重试 | 将过载、重试、提交状态和停服排空纳入首版设计。可能积压或漏记的判断来自静态审查 |
| [容器比较](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/common/src/main/java/com/daqem/grieflogger/block/container/ContainerTransactionManager.java#L22-L93)在开关时扫描、线性匹配，最坏为 O(n²)。[查点](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/common/src/main/java/com/daqem/grieflogger/database/repository/ContainerRepository.java#L212-L251)会取完整历史并逐行解码 | 单独测试大型容器与热门坐标。玩家打开箱子期间发生的净变化不能直接归给该玩家 |
| [动作集合](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/common/src/main/java/com/daqem/grieflogger/model/action/Actions.java#L11-L17)来自三组枚举，[lookup](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/common/src/main/java/com/daqem/grieflogger/command/LookupCommand.java#L87-L96)固定合并四类历史 | 新类型应自动获得最小查询与显示能力。专用筛选、富文本和恢复逻辑可以后加 |

其他候选也提供了对照。[CervLogger 1.1.0 发布源码](https://modrinth.com/mod/cervlogger/version/5DG9vsGQ)采用单写线程、WAL 和每批最多 1,000 个普通任务，队列仍无界。[AquaGuard](https://github.com/denfry/AquaGuard/blob/14a52c0341c8d92341524cbefcbe4a2ced608851/common/src/main/java/net/denfry/aquaguard/database/DatabaseManager.java#L202-L267)在积压达到 25 万条时拒收新记录并告警。[CoreProtectNeo](https://github.com/ljmrhj/CoreProtectNeo/blob/1fb22883c3d087f5a72b3dc54b1ea04c53d4e0db/src/main/java/net/coreprotect/command/CommandHandler.java#L260-L334)的命令存在同步查库和集中修改世界的路径。这些数值是上游实现，不能直接作为本项目默认参数。以上均未在目标整合包压测。

**复现 GriefLogger 对照环境时**，选择 `grieflogger-neoforge-9.1.0.jar`，用 Java 21 启动独立服务端。其[构建配置](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/gradle.properties)使用 NeoForge 21.1.268，直接前置为 Knot 9.2.0 起、YAML Config 9.1.0 起，后者在发布平台另列 UI Lib。保留默认 SQLite、索引开启、每 20 tick 调度的配置作为对照，记录实际依赖版本。这些前置与参数均不约束新项目。

## 3. 模块职责与依赖方向

主工程中两个模块的依赖方向为 **NeoForge 根项目 → `:audit`**。用编译类路径隔离平台依赖，同一模块内用 Java 包划分职责。附属可以同仓维护，也可以另建仓库，各自独立构建。主构建没有对附属或其目标模组的依赖。

| 归属 | 应承担的工作 | 边界 |
|---|---|---|
| `:audit` 的 `api` 包 | 事件值、类型声明、提交、回执和授权查询契约 | 只用纯 Java 类型，公开签名不暴露实现或 JDBC |
| `:audit` 的 `core` 包 | 注册校验、受理队列、事务完整性、幂等策略、读写调度、查询规则和诊断 | 定义内部存储接口，不依赖游戏类或具体存储实现 |
| `:audit` 的 `storage.sqlite` 包 | 连接、语句复用、物理事务、迁移和索引 | 实现核心定义的接口，不向附属开放连接或提交权限 |
| 根项目的 `api.neoforge` 包和平台实现 | 平台入口、会话、快照、空间解析、权限和线程调度 | 启动时装配核心与 SQLite。所有游戏对象留在平台侧 |
| 根项目的原版采集和命令 | 确认原版操作结果，提供查点、翻译与展示 | 通过公开接口写入和查询，不直接访问内部队列或表 |
| 独立兼容附属 | 识别目标模组的操作或解析特殊空间，维护对应采集点和 Mixin | 对 WorldScribe 只使用两个公开包，目标模组类留在附属中 |

表中包名相对于 `cn.qwaecd.worldscribe`。首版由主模组提供 `api` 与 `api.neoforge` 两组公开接口。附属编译时可以看见主包内的其他公开类，只有这两组接口属于兼容承诺。通过依赖检查和评审限制跨包访问。

**用两组测试验证分层。** 先在没有 Minecraft 和 NeoForge 的 JVM 中单独编译、测试 `:audit`，包括写入临时 SQLite、重启和查询。再以主模组 JAR 为唯一的 WorldScribe 编译依赖，在独立工程编译附属，按需引入平台与目标模组。用正式打包的主模组和附属联合验证，最后移除附属检查历史。

## 4. “注册记录事务”应当怎样工作

### 4.1 三个不同的概念

| 概念 | 谁决定 | 示例 |
|---|---|---|
| 记录类型 | 扩展在注册期声明，核心校验并保存定义 | `warehouse_audit:transfer` 的第 1 版，表示一次仓储搬运，声明可用的公共字段及扩展数据版本 |
| 记录事务 | 采集端确认一次业务操作后提交，含一条或多条关联事实 | 从 A 实际取走 12 件并把 12 件送到 B。两条事实同属一次搬运 |
| 数据库事务 | 核心决定哪些记录事务一起提交，由存储实现执行 | 同一批可以包含多次搬运。一次已受理的搬运不能只持久化一半 |

**数据库原子性仅约束审计记录。**游戏世界已发生的操作不会随数据库回滚而撤销。大型任务可以按真实完成的子操作分组，用共同的关联 ID 追踪。若一项不可分的操作超过允许大小，应明确拒绝或使用已设计的专用路径，不能悄悄截断。

### 4.2 接入过程

1. **获取公开契约**。首版以已构建的主模组 JAR 作为编译期依赖，配合[对外 API 示例](AUDIT_EVENT_API.md)、版本范围和测试夹具使用。运行时安装主模组，附属不得把主包或同名契约类打入自己的 JAR。
2. **声明能力**。扩展提供来源 ID、稳定类型键、载荷版本、公共字段映射及可选的校验、解码和展示能力。仅补充已有行为的采集时应能直接使用内置类型，无需为每个模组复制一套定义。
3. **集中注册**。平台收集声明，核心检查所有权、重复键、版本和限制，返回可用类型或明确诊断。按确定的规则处理冲突，不靠加载次序覆盖。建议在运行前冻结目录，迟注册明确失败。定义可以跨会话复用，写入句柄应绑定当前服务器。
4. **监听并确认**。第三方可在自己的模组内调用，也可编写独立联动 JAR。优先用目标模组公开能力和平台事件。确有缺口时，针对目标模组的局部 Mixin 属于适配器的备选方案，需单独验证版本和失效行为。接入机制本身不需要注入审计核心。
5. **提交快照**。在允许访问游戏对象的线程提取必要值，提交后不再依赖玩家、世界或容器仍然存在。交付给核心的是数据，禁止通过闭包把任意数据库工作带进写线程。
6. **观察与查询**。调用方立即获知受理或拒绝。需要最终结果时异步观察提交状态。内置通用查询按公共字段工作，专用解码器缺失时仍显示类型、版本、来源、对象和实际变化。

建议为常规联动保留两条路径，避免每位作者都要编写编解码器和专用查询。

| 扩展作者要做的事 | 作者需要提供什么 | 框架默认完成什么 |
|---|---|---|
| 补充已有行为，例如另一台机器放置方块 | 声明采集来源，复用内置动作，提交实际变化和主体快照 | 执行同样的校验、去重约定、持久化、授权查询和基础展示 |
| 注册全新行为，例如仓储搬运 | 声明自己的类型键、版本和公共字段，提供可选的附加数据 | 让该类型自动出现在类型列表和过滤条件中，使用通用格式展示，即使没有专属渲染器也能工作 |

扩展的注册失败要能追到具体模组、类型与冲突原因。不要在持有数据库写锁时运行扩展回调。可选解码器或展示逻辑异常时应回退到公共字段，避免破坏其他来源的读写。

### 4.3 一位外部作者的最小接入示例

假设第三方作者发布 `warehouse_audit`，目标模组 `warehouse` 提供一次搬运结束后的回调。以下均为虚构名称和伪代码，用于评审接入成本，不代表现有方法签名。

```text
注册阶段
    transfer = 公开目录.声明(
        类型键 = "warehouse_audit:transfer", 载荷版本 = 1,
        公共分类 = "inventory.transfer", 来源 = "warehouse_audit"
    )

服务器就绪后
    writer = 获取本次服务器的提交入口

目标模组完成搬运时
    如果是模拟、已取消或实际搬运量为零，返回
    如果只能确认一端变化，按单端变化记录，不推测另一端
    如果已确认两端变化
        取本次操作的稳定标识，构造如下快照
        result = writer.尝试提交(transfer, 快照)
        若拒绝，按原因计数并交给预定的过载策略
        若受理且需要确认，异步观察最终状态，禁止在 tick 线程等待
```

一次请求搬运 64 件、最终成功 12 件的示例快照如下。为便于阅读使用 JSON，实际编码和 SQL 布局待选。数量采用带单位的整数。示例中的正负数表示两个端点的库存变化。

```json
{
  "type": "warehouse_audit:transfer",
  "payloadVersion": 1,
  "producer": "warehouse_audit",
  "sourceMod": "warehouse",
  "scope": "server-a/save-7",
  "eventId": "warehouse/job-734/step-2",
  "correlationId": "warehouse/job-734",
  "occurredAt": "2026-12-25T09:10:11.123Z",
  "initiator": null,
  "executor": {"kind": "machine", "id": "warehouse:sorter", "instance": "sorter-42"},
  "owner": {"kind": "player", "id": "75163ff1-6a68-4ef6-a3d9-73b949e19c7f"},
  "outcome": "applied",
  "evidence": "confirmed",
  "effects": [
    {
      "target": {"space": "minecraft:overworld", "x": 12, "y": 64, "z": 8},
      "resource": {"kind": "item", "id": "minecraft:iron_ingot"},
      "delta": -12, "unit": "item"
    },
    {
      "target": {"space": "minecraft:overworld", "x": 18, "y": 64, "z": 8},
      "resource": {"kind": "item", "id": "minecraft:iron_ingot"},
      "delta": 12, "unit": "item"
    }
  ],
  "payload": {"requested": 64, "route": "blue"}
}
```

**从任一端坐标都应能查到同一次搬运。** 按事件统计得到一次，按端点统计得到两条变化。全局搬运量为 12，不对两端的绝对值求和。发起人未知，设备所有者单独可查。卸载扩展后依旧能解释这一组变化，即使已无法解释 `route`。

再用一个没有方块位置的事件检验抽象。例如 `claim_audit:member_changed` 只带领地标识、成员、操作者和权限前后值。若必须捏造坐标、增加核心枚举或改通用命令才能查到它，当前扩展模型需要调整。

### 4.4 数据模型约束与演进

- **平台无关的值**。核心使用稳定字符串、数值、时间、可选身份、不可变列表和有界字节数据。维度和物品可保留完整命名空间文本。平台桥接层提取快照，禁止向 `:audit` 传递 `Level`、`BlockPos`、`ResourceLocation`、`ItemStack`、NBT 实例、注册表持有者、NeoForge 事件、聊天组件及模组私有对象。平台专有快照需附编码与版本，核心仅按受限数据处理。
- **身份与位置**。区分发起者、实际执行者、设备所有者和来源模组。设备型号与实例区分存储。机器位置和作用目标可不同。世界、存档或服务器的稳定范围由平台提供，避免两个世界同一坐标串账。允许无位置的网络、实体或权限对象。明确保存未知与推断，不能把观察者默认为责任人。
- **变化内容**。公共字段足够解释基础操作，按需存资源键、带单位的实际增减量、组件差异、前后状态或摘要。摘要只能证明差异，无法恢复完整状态。扩展载荷限制大小、嵌套深度和解码成本，异常时仍能读公共字段。敏感的聊天、指令和物品私有数据另设采集、可见性及保留策略。
- **标识和时间**。建议在同一 `scope + producer` 下用 `eventId` 唯一标识一次记录事务。重试沿用原 ID，不同事件可以共用 `correlationId`。时间戳用于展示，持久化序号用于稳定排序。若需要还原采集顺序，另存会话与采集序号。进程重启后不可仅用从零开始的 tick 计数作唯一键。
- **四种版本分开管理**。接入契约版本决定扩展能否加载，类型及载荷版本决定历史如何解释，数据库版本决定迁移，MC 与目标模组版本用于判断原始快照能否还原。类型键不可重新赋予另一种含义。扩展移除、版本回退或解码失败时保留原数据，默认只读展示。历史类型的最小元数据需随库保存。
- **区分重试和重复采集**。同一键同一内容重复提交仅产生一份结果，同键不同内容报告冲突。多个采集点看到同一变化时，优先为具体行为指定一个主记录方，必要时由同一个操作上下文传递标识。各适配器独立生成随机 ID 不能解决交叉采集的重复问题。同一 tick、坐标、物品和玩家相同也可能是两次合法操作。

## 5. 平台落地时应核实的行为

首版按 [NeoForge 1.21.1 的 Java 21 环境](https://docs.neoforged.net/docs/1.21.1/gettingstarted/)评估。下文列出候选接入点和已查明的行为，实际类名、映射与注入位置需对照新仓库锁定的二进制与源码。

### 5.1 注册与生命周期

- [NeoForge 事件文档](https://docs.neoforged.net/docs/1.21.1/concepts/events/)区分运行时游戏事件总线和各模组的加载事件总线。多个加载阶段允许并行。不要靠构造器先后顺序注册全局单例。可比较由宿主集中发起的注册窗口和加载期的模组间通信 IMC。若用 IMC，可在发送与接收阶段传递类型声明，常规记录走已解析的提交入口。
- 将“整个进程加载一次的类型定义”和“每个服务器实例的存档、队列、线程、缓存”分离。沿[服务端生命周期](https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/server/ServerLifecycleHooks.java#L95-L123)验证打开数据库、迁移、就绪、停止受理、排空和关闭。启动失败不得继续无界收集。旧会话的写入句柄不能写入新存档。
- [模组依赖声明](https://docs.neoforged.net/docs/1.21.1/gettingstarted/modfiles/)中的可选依赖仍需验证版本。宿主单独启动时不得预加载缺失的目标类。独立兼容附属声明所需的主模组和直接适配的目标模组版本。若声称支持缺少某依赖，必须实测缺失组合，包括 Mixin 配置及类加载。
- 优先只从逻辑服务端采集，区分[物理端与逻辑端](https://docs.neoforged.net/docs/1.21.1/concepts/sides/)。客户端表现不能作为已发生变更的唯一依据。只在允许的游戏线程访问游戏状态，来源回调若来自后台线程，先确认目标模组提供的线程与快照约定。

### 5.2 用真实联动验证模型

| 场景 | 观察到的行为 | 需要通过的测试 |
|---|---|---|
| 原版破坏、放置 | [NeoForge BlockEvent](https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/event/level/BlockEvent.java#L51-L94) 的破坏事件表示尝试，放置事件也可取消 | 取消不产生成功变化。验证最终状态与这次调用的因果关系，避免仅比较下一 tick 的状态而漏掉同 tick 多次操作 |
| Mekanism 数字采矿机 | [1.21.1 对应分支](https://github.com/mekanism/Mekanism/blob/1.21.x/gradle.properties#L4-L14)的 [canMine](https://github.com/mekanism/Mekanism/blob/1.21.x/src/main/java/mekanism/common/tile/machine/TileEntityDigitalMiner.java#L559-L567) 用[模拟所有者身份的假玩家](https://github.com/mekanism/Mekanism/blob/1.21.x/src/main/java/mekanism/common/base/MekFakePlayer.java#L43-L54)发送破坏事件，之后[还要检查掉落物与替换条件](https://github.com/mekanism/Mekanism/blob/1.21.x/src/main/java/mekanism/common/tile/machine/TileEntityDigitalMiner.java#L468-L496) | 输出满、权限拒绝、替换失败均不产生成功采矿记录。成功时只记一次，保留设备来源，能区分所有者和手工开采 |
| AE2 网络 | [MEStorage](https://github.com/AppliedEnergistics/Applied-Energistics-2/blob/1.21.1/src/main/java/appeng/api/storage/MEStorage.java#L62-L83) 可[模拟或实际执行](https://github.com/AppliedEnergistics/Applied-Energistics-2/blob/1.21.1/src/main/java/appeng/api/config/Actionable.java)，返回实际处理量。[IActionSource](https://github.com/AppliedEnergistics/Applied-Energistics-2/blob/1.21.1/src/main/java/appeng/api/networking/security/IActionSource.java#L47-L87) 可同时提供机器与玩家 | 模拟不计实际变化。请求 64、实际返回 12 时记 12。网络和底层仓储均被观察到时避免双计 |
| NeoForge 物品处理器 | [IItemHandler.insertItem](https://github.com/neoforged/NeoForge/blob/1.21.1/src/main/java/net/neoforged/neoforge/items/IItemHandler.java#L40-L66) 返回未插入的余量，提取则返回实际取出的物品 | 同样请求插入 64，返回余量 52 时记入 12。模拟调用及完全拒收均记零次实际变化 |
| 多人容器与自动化 | 开箱与关箱之间的差异只说明期间的净变化。管道和其他玩家可能同时改动同一容器 | 两人同时开箱、管道搬运、同物品不同组件、双箱和快速移动分别验证。只能确定净变化时，标记来源不确定，不强行分配给某个打开者 |

针对采矿机的风险有可核查的路径。[Knot 9.2.1](https://github.com/DAQEM/Knot/blob/130857528c3ac02078e73f1fb86d36ae484477bb/neoforge/events/src/main/java/com/daqem/knot/neoforge/events/NeoForgeEventHooks.java#L242-L254)会转发破坏事件，GriefLogger [在事件回调里发起记录](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/common/src/main/java/com/daqem/grieflogger/event/block/BreakBlockEvent.java#L18-L40)。由此推断可能误记探测动作，是否实际落库还取决于事件链及数据库状态。上述例子是验证样本，不代表首发必须支持全部联动。

## 6. 写入、故障与查询的设计底线

### 6.1 对调用方说清楚记录到了哪一步

| 状态 | 调用方可以相信什么 | 验证重点 |
|---|---|---|
| 拒绝 | 本次没有被受理，原因可区分，如未就绪、类型无效、数据过大、过载、停服 | 采集回调能迅速退出，无忙等、无逐条刷屏、无第二个无界重试队列 |
| 已受理 | 核心已经接管该快照。若仅进入内存，进程被杀时可能丢失 | 状态对外清晰，不宣称已经写入数据库 |
| 已提交 | 数据库事务已经成功提交，后续新读事务可查。断电持久性取决于存储配置 | 不在提交前发送成功回执。分组内的所有事实同时可见 |
| 已知失败或结果待核实 | 确定回滚可按策略重试。提交结果不明时先核对原记录 ID | 不换 ID 盲目重发，不把未知归为成功或失败，失败与重试可监控 |

若项目要求“返回受理就能抗进程崩溃”，需单独设计可恢复的持久缓冲及确认时点。异步写入缓冲前的内存阶段仍有丢失窗口，SQLite 的 WAL 无法保护尚未交给 SQLite 的记录。长期输入超过存储能力时，有限缓冲、主线程永不等待、零丢失无法同时保证。**确定持久化策略前要给出允许损失的事件类别、故障窗口和容量耗尽后的行为。**

### 6.2 首个 SQLite 实验方案

1. **采集线程限制工作量**。只做成功判定、必要的快照和有界入队。SQL 准备与执行、同步磁盘等待、全量历史生成、大规模压缩都不进入常规 tick 路径。涉及注册表的转换要验证线程要求，不能把整个世界对象交给后台。单条记录和大容器快照也需预算。
2. **以完整记录事务为队列单位**。同时限制条数和估算字节，统计已出队但尚未提交的部分。建议一个写线程独占写连接，复用预编译语句和常用 ID。按数量、数据量及最长等待时间触发批次，避免每条单独提交或一直取到队列为空。明确同一来源的顺序规则、重试时是否允许越序。
3. **隔离故障**。可恢复的锁冲突仅在后台限次退避。单项格式异常应能定位并隔离，不让整批永久阻塞或无声消失。满盘、只读、迁移失败时切换到可见的故障状态。正常停服先关闭入口，再在有时限的流程里排空、提交、关闭，超时报告未确认数量和恢复办法。
4. **验证 WAL 和磁盘代价**。本地磁盘先试 WAL 与独立读连接。SQLite 同一时刻只有一个写入者，长读可能拖住检查点。测试中记录 WAL 大小和检查点耗时。对照 `FULL` 与 `NORMAL`，后者在掉电或系统崩溃后可能丢失近期已提交事务。不要为提高跑分默认牺牲耐久性。[WAL 原理](https://www.sqlite.org/wal.html)与[同步等级](https://www.sqlite.org/pragma.html#pragma_synchronous)
5. **使用真实发布包验证**。把开发运行、实际 JAR 启动、目标服务器操作系统、其他携带 SQLite 驱动的模组一起纳入测试。GriefLogger 对[原生库重定位和打包验证](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/buildSrc/src/main/groovy/multiloader-loader.gradle#L119-L167)有专门处理。借鉴其测试目标，具体打包方式按新工程选择。

### 6.3 存储布局与管理员查询

建议先比较两种布局。方案 A 将公共字段与扩展载荷放在统一事件表，适合单一目标占多数的工作负载。方案 B 分开存储事务头与多条变化明细，适合查两端位置及关联操作。用第 4 节的搬运案例实测写放大、数据量、查询计划和迁移成本。频繁检索字段需要能索引，避免每次查点都扫描和解码所有载荷。扩展作者无需自建表才能首次接入。

- **查询语义**。先覆盖按时间、世界与坐标、玩家或设备、来源模组、类型及记录 ID 过滤。明确结果按事务还是明细计数，部分筛选命中后能否展开整组。玩家查无匹配时返回空结果或报错，禁止自动放宽条件。
- **分页与线程**。优先按时间与稳定序号做游标分页，限制范围、并发和单页结果。后台读取只解码当前页。回到平台线程后，发送结果前再次检查服务器会话、接收者和权限是否仍有效。权限检查覆盖查点、补全、导出和展示，扩展不得从提交入口自动取得全库读取权限。
- **演进**。验证旧库升级、迁移失败后的备份恢复、保留期清理及卸载后的历史读取。清理以完整记录事务为单位。历史回滚若进入范围，需另行定义前后状态完整性、当前状态冲突、模组缺失和重复执行检查。仅有审计摘要的记录保持只读。

## 7. 给新仓库的选型清单

先用最小可运行样例回答这些问题，验证通过后再并行开发更多联动。每个决定记录所选方案、被放弃的方案、证据、已知限制和重新评估的条件。

| 选择 | 建议先试 | 会改变选择的证据 |
|---|---|---|
| 如何验证两模块边界 | `:audit` 脱离游戏测试，根项目装配主包，独立附属只使用公开包 | 若内部类被反复误用或需要稳定 SDK，再评估单独导出 API。若存储实现需要独立演进，再评估拆分存储 |
| 提供怎样的扩展入口 | 公共注册窗口与类型句柄，平台负责发现，运行期直接提交 | 在实际加载器中比较独立联动、目标模组自行接入、目标缺失、加载并发和契约版本不匹配。只有明确需求时再考虑热注册 |
| 如何采集真实变化 | 原版与专用采集使用同一契约，为各动作选定可信的完成点 | 如果公共事件只有尝试阶段，验证更靠近成功结果的回调。不能证明成功时降低记录置信度或不计入实际变化 |
| 怎样保存数据 | SQLite 首试，比较统一表和事务头加明细。普通字段可检索，扩展数据有版本 | 用真实吞吐、热点查询、历史增长、损失容忍度和恢复成本决定是否增加持久缓冲或其他数据库 |
| 首版交付什么 | 原版方块变更、通用查点与筛选、独立扩展示例、诊断与故障测试 | 从整合包选择一个高频机器和一个存储系统验证。容器、物品、实体、会话、聊天和指令按管理需要排期 |

## 8. 验收与 Agent 协作

### 推荐的验证顺序

1. **先验证公开接入**。用 `:audit` 的纯 JVM 测试跑通第 4 节两类记录，覆盖同键冲突、迟注册、超大载荷和旧版读取。独立作者使用已构建的主模组 JAR 和示例接入一个新类型，检查只调用公开包，主包、通用 SQL、命令和动作枚举保持不变。
2. **验证真实环境**。原版玩家破坏一块方块，操作成功后可按位置和操作者查询。用独立联动 JAR 注册第二种类型，验证目标存在、缺失、版本不匹配、扩展卸载和服务器重启。补测取消、模拟、部分成功、重复观察及同 tick 两次真实操作。
3. **验证负载与故障**。比较无审计、GriefLogger 9.1.0、新实现三组，保持世界副本、机器数量、速率、预热、JVM 与磁盘一致。仅在可比行为上比较吞吐，额外覆盖的事件单独报告。在隔离测试库中模拟慢写、锁冲突、单条坏数据、满盘和强制退出，并与正常停服重启比较，核对每类已受理记录的去向。
4. **最后扩展覆盖**。先由一位负责人维护契约、迁移、成功判定和重复采集规则。其他 Agent 按模组并行提交适配器及测试。新增字段先判断能否由已有公共字段或版本化载荷表达，再讨论修改核心。每次改接入契约都用上一版独立扩展做兼容验证。

### 性能与正确性如何判定

| 观察项 | 至少保留的证据 |
|---|---|
| 实际行为 | 用世界前后状态、库存变化和可控操作脚本作独立依据。分别统计成功、漏记、重复、误记、错误归因和明确拒绝。禁止只看数据库行数 |
| 服务器影响 | 每 tick 耗时（MSPT）的 p50、p95、p99 与超过 50 ms 的比例，采集回调耗时、GC 暂停和峰值堆占用。区分无审计基线已有的负载 |
| 存储能力 | 每秒受理及提交的事务数、每秒变化明细数与字节量、队列深度、最早一条未提交记录已等待的时间、提交延迟、停载后清空耗时、批量大小、失败及重试次数 |
| 查询与恢复 | 热门箱子、跨维度同坐标、宽时间范围、分页期间并发写入。记录首屏延迟、主线程耗时、重启后的记录缺口和恢复结果 |

**建议先以正确性作为首轮通过条件。** 受控正常负载中，已确认成功的测试操作无漏记、无重复、无错误归因，模拟和取消不计入成功。过载时内存有界，拒绝、失败及未确认量可见，停载后能排空或明确报告故障。具体 p99 增量、持续事件率、最大允许提交延迟、保留期和异常损失窗口由目标服务器实测前约定，本文没有给出未经验证的性能承诺。

### 可直接复用的回归范围

GriefLogger [14 个游戏场景](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/mc-test/scenarios/logging.yaml)涵盖加载建库、方块放置与破坏、桶、主动丢弃、死亡掉落、工具损坏、消耗与投掷射击、双箱、盔甲架、爆炸、末影人搬运、重启后历史、指令补全与记录、管理员权限。其[启动配置](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/mc-test/config.yaml#L1-L10)仍指向 26.4。可移植行为断言，不能把旧表结构或测试结果直接当成 1.21.1 的验收标准。直接移植并分发上游代码时核对[仓库许可](https://github.com/DAQEM/GriefLogger/blob/177ef2ec750fc6643c7ff4b2ea28bbeed1526420/LICENSE)与 [Apache 2.0 第 4 条](https://www.apache.org/licenses/LICENSE-2.0#redistribution)。

**架构验证阶段的交付物**包括一份有取舍依据的架构决定、一份第三方接入示例、一个可复现的测试环境清单，以及含正常与故障结果的验证记录。本文是立项输入，不代表这些实现与验证已完成。
