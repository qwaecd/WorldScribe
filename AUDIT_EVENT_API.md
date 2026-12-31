# WorldScribe 对外事件 API 设计

**评审稿，面向 Minecraft 1.21.1 / NeoForge / Java 21。** 本文定义同一服务端内独立模组可使用的接口。设计目标来自[立项简报](AUDIT_PROJECT_BRIEF.md)，数据与证据沿用[事件模型](AUDIT_EVENT_MODEL.md)，构建与交付以[两模块架构](AUDIT_ARCHITECTURE.md)为准。

**实现进度**　主包已提供加载期声明、设置入口、会话写入、回执和独立空间解析器。参见[快速接入与可编译示例](examples/p5/README.md)、[纯 Java 契约](audit/src/main/java/cn/qwaecd/worldscribe/api)和[平台入口](src/main/java/cn/qwaecd/worldscribe/api/neoforge)。文中示例用于说明接口，当前记录范围见[原版与模组分类](docs/README.md)。

**首版接入方式**。附属独立构建，编译时引用已构建的 WorldScribe 主模组 JAR，按需引入平台和目标模组。主包中的两组公开 API 见第 4 节。无需分别安装或发布两个 API JAR。

## 1. 附属作者能用它干什么

**给已有完成回调的方块加审计，只需声明一个属性，在确认成功后提交前后值。** 附属负责找到真实操作、区分操作者和目标。WorldScribe 负责生成记录、解析位置、持久化和查询。

| 调用方的需求 | 接入入口 | 边界 |
|---|---|---|
| 给一个方块补调速、开关或模式审计 | `intSetting`、`booleanSetting`、`keySetting` 和 `changed` | 设置的实际生效值，按原有查点命令展示 |
| 让机器也能记录原有动作 | `registry.use` 复用放置、破坏等内置定义 | 保留机器和联动来源，不能伪造真人操作者 |
| 自定义一种新操作 | `registry.define`、`session.bind`、`writer.trySubmit` | 一个操作可以包含多个对象、角色和变化，无需改核心枚举 |
| 为一类移动空间补定位 | `registerResolver` | 空间附属提供坐标解释，所有走平台定位的方块共用 |
| 追踪自己提交的结果 | `Admission` 和可选提交回执 | 只能得知本次提交结果，无权遍历其他记录 |
| 做管理工具或查询界面 | 经授权的 `AuditReader` 和只读 `EventView` | 按服务端授权限制范围、字段、页大小和并发 |
| 做实时告警 | 后续可选的 `onCommitted` | 单独授权，首版不依赖全服事件推送 |

例如一名玩家改了船上转速控制器的目标转速，告警附属、查点工具和审计数据库看到的应是**同一件事**。

```text
Create 服务端操作完成
  → 方块附属确认操作者、目标和 16 → 64 RPM
  → NeoForge 桥接层在游戏线程解析格位，冻结快照
  → 核心校验并有界入队                 → 调用者立即得到受理结果
  → 写入线程提交完整事件              → 已申请回执的调用者异步获知结果
  → 已提交历史可查                    → 可选的授权通知
```

游戏事件由原版、NeoForge 或目标模组产生。审计事件描述已经确认的事实。注册、就绪、关闭是框架生命周期回调。三者分开，避免其他模组把审计通知当成能取消游戏操作的钩子。

## 2. 给一个方块加审计

### 2.1 有明确的完成点

以下是独立联动 `ws_create` 的示意类。它声明一个整型设置，在实际设置生效时由联动代码调用 `onSpeedApplied`。这个方法名由作者自定，WorldScribe 不会根据名字监听它。

```java
package example;

import cn.qwaecd.worldscribe.api.Admission;
import cn.qwaecd.worldscribe.api.neoforge.BlockSetting;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

@Mod("ws_create")
public final class CreateAudit {
    private final BlockSetting<Integer> rpm;

    public CreateAudit(IEventBus modBus, ModContainer self) {
        var addon = WorldScribeApi.attach(modBus, self);
        rpm = addon.forMod("create")
            .intSetting("ws_create:target_speed", "目标转速", "RPM");
    }

    public Admission onSpeedApplied(ServerPlayer player, BlockEntity controller,
                                    int before, int after) {
        return rpm.changed(player, controller, before, after);
    }
}
```

`rpm` 是桥接层保存的声明句柄，可以跨服务器启动复用。它不持有世界、玩家或旧会话写入器。同步调用 `changed` 时，桥接层从实际服务端目标确定当前会话，检查玩家和目标属于该会话、线程正确且目标有效，再使用已绑定的写入口。设置句柄会自动绑定。延迟任务须保留原会话令牌和不可变快照，禁止在新存档里重新绑定旧任务。

| 附属提供 | 框架生成或补全 |
|---|---|
| 附属身份和观测来源 | `producer=ws_create`，`sourceMod=create`。`forMod` 不授予代替其他模组注册类型的权限 |
| 字段键、中文名、单位 | 类型 `ws_create:target_speed@1`，同名 `facet`，公共标签 `worldscribe:block_setting`。名称和单位随类型历史保存 |
| 直接操作的玩家和目标 | `executor` 及直接证据、方块注册键、主格位和按需采集的事发世界格 |
| 生效前后的两个整数 | 一条 `State` 事实，依据为 `BEFORE_AFTER`。相等时短路，跳过定位和入队 |
| 一次同步调用 | 由宿主补范围、时间和操作 ID，查询时读取公共字段。已有稳定操作号的来源可改用 `Draft.at` |

宿主的便捷入口用 `Draft.now()` 同时生成毫秒时间与 UUIDv7。附属自建草稿时也可使用它。已有稳定 ID 和发生时间的操作使用 `Draft.at(id, occurredAt)`，原有 ID 不需要转换。重试应复用原键、原时间和相同内容，再次调用 `now()` 会产生另一条事件。查询按发生时间和入库序号排序，不依赖 ID 的格式或单调性。

开关用 `booleanSetting`，模式用 `keySetting` 传稳定的键。没有方块实体时在操作完成处调用 `changed(player, level, pos, before, after)`。机器、代理、多人合作和跨时间观察走第 3 节的通用入口，真人便捷入口遇到假玩家会返回 `Rejected(FAKE_PLAYER)`。

### 2.2 只有目标模组内部知道结果

如果回调只有右键、请求值或取消状态，声明一个字段仍不足以生成成功记录。优先找目标模组的完成回调。必要时附属可以在目标模组中选取局部采集点，不用向 WorldScribe 注入代码。

例如 [Create 数值设置路径的分析](AUDIT_EVENT_MODEL.md#42-目标模组只有设置入口)表明，输入还会经过方向转换和限幅。可以由 **Create 联动**提供一次共用设置采集。其他附属只声明匹配的行为实例和字段。

```text
settings.watch(SpeedControllerBlockEntity.class, be -> be.targetSpeed, rpm)
settings.watch(CreativeMotorBlockEntity.class, be -> be.generatedSpeed, motorRpm)
```

`settings.watch` 是 Create 联动可选择提供的便利方法。命中后在同一调用中比较真实前后值，再走上面的提交入口。同一设置路径选择手动提交或共用采集之一。仅按玩家、时间、坐标去重会吞掉同 tick 的第二次合法操作。

## 3. 框架提供哪些事件

### 3.1 复用动作、声明字段、自定义类型

主包内置放置和破坏两种动作。原版采集器和外部附属使用相同的注册、校验与查询入口。**类型定义说明可以记录什么，采集器决定哪些操作会被记录。**

| 业务语义 | 声明方式 | 提交时至少需要什么 |
|---|---|---|
| 成功放置 | `registry.use("worldscribe:block_place", 1)` | 每个实际受影响格的放置前后状态、有效的完成依据。多格放置用一个事件 |
| 成功破坏 | `registry.use("worldscribe:block_break", 1)` | 真实移除结果及前后状态。替换后可能是流体等状态，不能固定写空气 |
| 修改设置 | `forMod(...).intSetting(...)` 等 | 每个属性有自己的类型键和版本。`worldscribe:block_setting` 是跨模组筛选标签 |
| 成功打开某种终端 | `registry.define("terminal_audit:opened", 1, "打开终端")` | 一条带目标和完成依据的 `Occurrence`，不宣称动过库存 |
| 修改权限 | `registry.define("claims_audit:member_changed", 1, "成员改权")` | `State` 的目标为领地，`subject` 为受影响成员，另列操作者。无需坐标 |
| 仓储搬运 | `registry.define("warehouse_audit:transfer", 1, "仓储搬运")` | 双端库存证据充分时用 `move`，只有接口回执时按单端 `Amount` 记录 |

例如机械手破坏方块，加载时申请使用 `worldscribe:block_break@1`，就绪后绑定该类型。采集方在移除前保存方块快照，确认实际移除后提交一条方块状态变化。机械手记作执行者，若有可靠证据再关联所有者。管理员查「破坏」时能同时看到玩家和机械手的记录，还可以按执行者细分。若原版采集器已捕获同一路径，应先确定主采集方，防止重复写入。

一个业务类型可以组合以下三种事实。附属无需为每个方块派生事件类。

- `state(target, before, after, basis)` 描述属性变化。未知、不存在和具体值分别表示。
- `amount(target, resource, unit, signedDelta, measure, basis)` 描述库存变化或接口实际处理量。`move` 帮助生成有依据的双端配对。
- `occurrence(target, basis)` 描述一次已发生的行为。未证实的请求不能自动变成成功行为。

角色允许组合 `initiator`、`executor`、`owner`、`proxy` 及自定义角色。每个角色独立给出证据。玩家给机器设过一次参数，不足以把后续所有机器操作记在他名下。

### 3.2 需要跨多个对象时

下面的仓储业务逻辑只使用纯 Java 契约。它与第 2 节的方块示例使用同一份 WorldScribe 主包编译。独立附属的平台入口在加载期调用 `declare`，每次服务端就绪后用 `session.audit()` 和类型引用创建一个 `WarehouseAudit`。采集方已确认双方库存同步变化，调用时传入同一次操作的稳定 ID、发生时间和实际搬运量。

```java
package example;

import cn.qwaecd.worldscribe.api.*;
import java.time.Instant;

public final class WarehouseAudit {
    public static TypeRef declare(AuditRegistry registry) {
        return registry.define("warehouse_audit:transfer", 1, "仓储搬运");
    }

    private final AuditWriter writer;

    public WarehouseAudit(AuditSession session, TypeRef transfer) {
        writer = session.bind(transfer);
    }

    public Admission onMoved(String stepId, Instant at, Ref machine,
                             Target from, Target to, Resource item, long actual) {
        var draft = Draft.at(stepId, at)
            .sourceMod("warehouse")
            .executor(machine, Evidence.DIRECT)
            .move(from, to, item, "item", actual);
        return writer.trySubmit(draft);
    }
}
```

请求 64、实际搬运 12 时传 12。一次提交生成两条 `STOCK` 事实，分别为 −12 和 +12。两端都能查到同一事件，全局搬运量为 12。不能确认双端存量时不得使用这个示例。其他事件可用 `Draft.add` 组合事实，用 `correlationId` 串联各自独立完成的操作。不可分操作不得拆半入库。

## 4. 两组公开 API 的归属

| 对外 Java 包 | 所属编译模块 | 提供的能力 |
|---|---|---|
| `cn.qwaecd.worldscribe.api` | 纯 Java 子项目 `:audit` | 类型声明、角色与事实、不可变快照、会话写入、结果及只读查询契约 |
| `cn.qwaecd.worldscribe.api.neoforge` | 现有 NeoForge 根项目 | `WorldScribeApi.attach`、平台快照、方块便捷入口、空间解析器及生命周期桥接 |

- **平台边界**。纯 Java 接口只接收值。平台入口可以在游戏线程接收 `ServerPlayer`、`BlockEntity` 等对象，桥接层负责把它们转成不可变数据后再提交给 `:audit`。`AuditAddon.Session` 提供 `server()` 与 `audit()`，跨线程只传递冻结后的值。
- **附属边界**。同一个主包也包含核心、SQLite、平台桥接实现、原版采集和命令。编译时可以看见的实现类不在公开兼容范围内。附属只使用上表中的公开接口，不引用主工程源码、内部包或 `:audit` 子项目。
- **运行时交付**。由已安装的主模组提供唯一一份契约类。附属 JAR 不复制主包或 API 类。Create 共用设置采集和 Sable 解析器等目标专用能力随相应附属交付，各自独立升级。

如果将来其他作者需要独立的 SDK，再评估单独导出公开包或拆分 API 子项目。示例和测试夹具只服务于开发与验证。

### 4.1 声明与会话的生命周期

| 阶段 | 附属能做什么 | 框架的保证 |
|---|---|---|
| 构造与声明 | `WorldScribeApi.attach(modBus, self)` 创建本地声明集合。`addon` 提供 `AuditRegistry` 能力和平台便捷方法 | 此时可拿到声明句柄，不代表已获准写入。可选模组不存在时不能加载对应联动类 |
| 加载期集中登记 | 附属声明自己的类型、申请复用已有定义、注册位置解析器 | 在 `InterModEnqueueEvent` 封存并发送声明，在 `InterModProcessEvent` 核对发送者、定义和授权。先收齐定义再解析复用请求，冻结后拒绝迟注册 |
| 服务端就绪 | 需要显式会话的附属用 `addon.onReady(session -> …)` 回调内的 `session.audit().bind(type)` 绑定只写入口 | 在存档和迁移就绪后逐会话通知。平台回调在服务端线程执行，不持有数据库写锁 |
| 停止 | `addon.onClosing(session -> …)` 让附属解绑采集、释放自己的资源 | 先停止受理，旧句柄永久失效。排空已受理事件并报告未确认数。通知清理不等于排空完成 |

普通方块附属可省略两个会话回调。写入路径不经过 IMC，也无需向全局游戏事件总线同步广播每条记录。生产者身份取自通过加载器核验的模组容器。`ModContainer` 和 IMC 发送者信息只辅助识别，同 JVM 的模组须按可信代码部署。

注册以 `(typeKey, revision)` 标识定义，`define` 声明自有类型，`use` 申请使用已有类型。新类型自动加入类型目录和通用过滤条件。加载冲突时拒绝相关声明并报告具体模组和键，不能按加载顺序覆盖。修改字段含义时保留旧定义，语义改变时另用新键。已卸载的类型仍可查历史，不能再凭旧句柄写入。

### 4.2 空间是独立的扩展点

只写方块采集的作者不需要依赖 Sable。空间附属在加载期用 `addon.registerResolver(scheme, resolver)` 注册自己的版本化方案。游戏线程调用 `resolve(level, pos)`。写入用 `WorldScribeApi.capture`，查点用 `WorldScribeApi.position`，两者共用归属判定。投影函数只在开启采样、唯一认领并写入时执行。

| 结果 | 框架处理 |
|---|---|
| `BlockResolver.NotApplicable.INSTANCE` | 此解析器不负责。全部明确不适用且输入确为世界格时，走普通世界 |
| `new BlockResolver.Local(instance, cell, projection)` | 按存档、父维度、坐标约定、实例及局部坐标查点。样本只供按事发地调查 |
| `new BlockResolver.Unresolved(reason)` | 已知特殊目标无法可靠定位。拒绝该格位提交并诊断。多个解析器同时认领也按冲突处理 |

无空间附属的普通服直接取世界格。`recordWorldSample` 默认关闭，普通方块始终只存一组坐标。可用 `requiredResolvers` 指定必需方案，缺失时全服实时定位暂停，历史仍可通过 `local` 或 `incident` 读取。Sable 空间附属可以按子空间 UUID 和局部格位定位，移动和旋转后沿用同一个键。拆装后的新子空间必须另有映射证据才可关联。详见[移动空间建模](AUDIT_EVENT_MODEL.md#3-普通世界和移动空间如何共用查点)。

## 5. 外部能知道哪些结果

### 5.1 自己提交的一条记录

调用返回 `Admission`。游戏动作已经结束，审计拒绝或失败不能重放、取消或回滚该动作。

| 阶段 | 返回值 | 调用方应如何理解 |
|---|---|---|
| 同步 | `Unchanged` | 便捷入口确认值相同，未产生事件 |
| 同步 | `Rejected(reason)` | 未受理。队列按来源统计拒绝，定位问题在 `locationProblems` 中单独统计。假玩家和无效目标在平台入口直接返回 |
| 同步 | `Accepted(key)` | 核心接管快照，默认只保证进入有界内存队列。此时未必可查 |
| 异步 | `Committed` 或 `AlreadyCommitted` | 新事务已提交，或同键同内容已存在。只产生一份历史，后者不重复通知 |
| 异步 | `Conflict`、`Failed` 或 `Unknown` | 同键不同内容、确认写入失败或结果待核实。未知先核对原键，不能换 ID 重发 |

默认只取同步结果。需要最终结果时选择带回执的重载，例如 `writer.trySubmit(draft, observer)` 或 `rpm.changed(player, level, pos, before, after, observer)`。只对已受理的请求安排回执，框架在独立线程分发，禁止用 tick 线程等结果。提交与通知之间可能发生进程崩溃，回执不能代替持久化查询。高频普通提交无需为每条记录分配一个监听器。

事件键为 `(scope, producer, eventId)`，重试必须复用同一键和冻结内容。跨来源重复观察靠选择主采集点解决，框架不会按相似时间猜测两次操作相同。

### 5.2 查历史

P5 普通附属的 `session.audit()` 只写，即使传入 `Access.full()` 也无法取得读取器。命令工具可通过 `WorldScribeApi.history(source)` 核验真实命令来源，使用返回的 `reader()`，并在游戏线程展示前复查 `stillAuthorized(source)`。下面的示例按一个已解析主格位查询最近 20 条调速事件，地面和船上共用同一查询。

```java
package example;

import cn.qwaecd.worldscribe.api.*;
import java.util.concurrent.CompletionStage;

public final class SpeedHistory {
    public static CompletionStage<Page> recent(AuditReader reader, Position point) {
        return reader.find(Query.at(point)
            .type("ws_create:target_speed", 1)
            .limit(20));
    }
}
```

- `get(eventKey)` 按授权展开一次操作。`find(query)` 支持格位、事发地、时间、角色与对象、来源、类型或标签。按主格位的 `at` 和按事发世界格的 `incidentAt` 分开。多个事实命中时每个事件只返回一次。
- `EventView` 是按权限裁剪的不可变结果，包含事件键、发生时间、来源、类型与版本、可见角色、事实和命中项。按事件分页，游标绑定查询和会话。历史名称与单位来自类型目录。附属卸载后仍能显示「P · 目标转速 · 16 → 64 RPM」。
- 写入许可不授予历史读取、导出或读取私有载荷的权限。无权访问和无匹配分别处理，不能自动放宽条件。只在后台做有界查询，回到游戏线程显示前复核会话、接收者及权限。

第 2 节的调速记录在管理工具中可以呈现为下面的只读视图。为便于阅读，实例和玩家 ID 用简写。示例省略未启用的世界位置样本，字段只示意查询语义，具体的磁盘编码和导出格式另定。

```json
{
  "key": { "scope": "save-7", "producer": "ws_create", "eventId": "edit-42" },
  "type": { "key": "ws_create:target_speed", "revision": 1, "label": "目标转速", "unit": "RPM" },
  "sourceMod": "create",
  "occurredAt": "2026-12-25T09:10:11Z",
  "roles": [
    { "role": "executor", "who": { "kind": "player", "id": "P" }, "evidence": "DIRECT" }
  ],
  "facts": [
    {
      "target": {
        "object": {
          "kind": "block", "model": "create:rotation_speed_controller",
          "position": {
            "space": { "dimension": "minecraft:overworld", "scheme": "ws_sable:plot_center_v1", "instance": "U" },
            "x": 3, "y": 1, "z": -2
          }
        },
        "facet": "ws_create:target_speed"
      },
      "basis": "BEFORE_AFTER",
      "state": { "before": 16, "after": 64 }
    }
  ],
  "matchedFactOrdinals": [0]
}
```

换成地面控制器，`space` 只需维度键。查某一格时，`matchedFactOrdinals` 指向本次筛选命中的可见明细，便于区分一次多目标操作里究竟哪一端满足条件。

### 5.3 订阅别人的事件

首版建议只开放自己的提交回执和授权查询。将来有告警需求时可另加 `onCommitted(filter, listener)`，让获授权的工具按类型或标签观察新提交的事件。例如订阅 `worldscribe:block_setting` 可覆盖多种机器设置。

- 只分发成功提交且首次写入的只读结果。取消、拒绝、回滚和幂等重试不产生新通知。订阅方不能改单、取消游戏动作或延迟数据库提交。
- 每个订阅独立限流、限制待发数量并允许注销。慢消费者、异常和缺口必须可诊断。会话关闭或权限撤销即停止投递。实时通知不承诺必达。
- 需要可靠补读时另设计按提交顺序的游标和保留期。普通历史按发生时间分页，补写的旧事件可能落在已读时间之前，不能把两个游标混用。

## 6. 建议首版交付与验证

**首版验收**。在主工程之外，仅用已构建的主包作为 WorldScribe 编译依赖，接入一个方块设置。成功后能通过原命令按格位和玩家查到，移除附属重启后仍能读到名称、单位与前后值。再给第二个方块接入，主模组 JAR、表结构和命令保持不变。检查附属只引用公开包，没有重复打包契约类。

| 建议优先交付 | 后续按需要扩展 |
|---|---|
| 类型声明与复用、会话绑定、原版放置和破坏、方块设置便捷入口、通用多事实提交 | 更多模组的专用采集和行为匹配工具 |
| 统一位置解析契约、普通世界实现、虚构移动空间测试 | 在目标整合包验证 Sable 和 Create 联动 |
| 受理结果、自己的提交回执、授权查点和分页、无附属时的基础展示 | 跨来源实时订阅、可靠补读、专用渲染和私有解码 |

首版不向外提供通用 SQL、数据库事务控制、任意修改已提交历史的接口，也不把所有操作包装成可取消的 `Pre/Post` 游戏事件。核心负责审计记录的完整性，游戏操作是否允许由原有游戏机制和权限系统决定。

实际接入可参考 [Create 的设置声明](compat/create/src/main/java/cn/qwaecd/worldscribe/create/CreateAudit.java)和 [Sable 的位置解析器](compat/sable/src/main/java/cn/qwaecd/worldscribe/sable/PlotResolver.java)。
