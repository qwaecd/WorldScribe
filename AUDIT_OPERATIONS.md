# 操作审计清单

使用 Minecraft 1.21.1、NeoForge 21.1.268 和本轮构建的主包。普通服只安装主包即可。涉及 Create 的设置和自动化需要 [Create 附属](compat/create/README.md)。船上的所有方块操作都应安装 [Sable 定位附属](compat/sable/README.md)，建议在主包配置写入 `requiredResolvers=ws_sable:plot_center_v1`。航空学独有操作再安装 [航空学附属](compat/aeronautics/README.md)。四个工程没有新增对游戏模组的主包硬依赖。

本轮新增 52 个事件类型。主包新增 25 个，Create 附属新增 12 个，航空学附属新增 15 个。扳手拆卸复用原有的破坏类型。各种设备的配置操作共用设置类型，不能用类型数推算兼容的方块数。见[实测项目、数据和待验证范围](AUDIT_ACCEPTANCE.md#actions)。

## 采集原则

按服务端实际发生的操作记录。打开、查看、关闭容器，打开配置界面，预览配方，复制设置、查询历史均不产生相应写入。取消、被拒绝或最终状态不变的操作也不生成状态变化。机器不借物主或假玩家 UUID 冒充真人。指令、爆炸、死亡等已经完成的动作可单独记录，关联的物品或方块变化各有自己的证据，不应把事件数直接当成玩家点击次数。

参考 [CoreProtect 060d4da](https://github.com/PlayPro/CoreProtect/tree/060d4dae98577a03ca1fbe612376902d6dee4938/src/main/java/net/coreprotect/listener) 的操作分类，在 NeoForge 服务端实现，未打包或复制 Bukkit 代码。主要参照[方块监听](https://github.com/PlayPro/CoreProtect/tree/060d4dae98577a03ca1fbe612376902d6dee4938/src/main/java/net/coreprotect/listener/block)、[玩家物品及交互](https://github.com/PlayPro/CoreProtect/tree/060d4dae98577a03ca1fbe612376902d6dee4938/src/main/java/net/coreprotect/listener/player)、[实体放置筛选](https://github.com/PlayPro/CoreProtect/blob/060d4dae98577a03ca1fbe612376902d6dee4938/src/main/java/net/coreprotect/utility/EntitySpawnTracking.java)、[死亡处理](https://github.com/PlayPro/CoreProtect/blob/060d4dae98577a03ca1fbe612376902d6dee4938/src/main/java/net/coreprotect/listener/entity/EntityDeathListener.java)。保留本项目对只读操作的限制，未采集聊天、会话、IP 或逐次攻击。

## 主包

下表各类型使用 `worldscribe:` 前缀。按一次操作内的首次旧值和返回后的实值比较。位置使用所在维度和实际格位，已解析的船上位置保存 UUID 和局部格，事发地采样仍默认关闭。

| 类型 | 采集内容 | 边界 |
|---|---|---|
| `block_place`、`block_break` | 正常放置、挖掘前后的方块注册名和状态。一次多格放置共用事件键 | 旧有 BlockItem 和玩家移除路径，独立开关 `placements` 和 `breaks` 仍生效 |
| `container`、`drop`、`pickup` | 玩家存取、主动丢弃和实际拾取物品及数量 | 结算真实目标库存的净变化，详见[物品审计](tools/acceptance/ITEMS.md) |
| `craft`、`trade` | 合成结果、村民交易及实际投入变化 | 结果槽成功取出且存在消耗，按点击合并 |
| `armor_stand`、`item_frame` | 盔甲架换装、展示框放入、旋转和取下 | 处理实际变化，不逐次记录攻击 |
| `bucket_empty`、`bucket_fill` | 桶倾倒或收取时的液体格、含水状态、炼药锅变化 | 只记改变的格，蒸发且无变化、自然水流不写入 |
| `ignite`、`tnt_prime`、`explosion` | 打火石或火焰弹点火、已加入世界的引燃 TNT、爆炸造成的格位变化 | 引燃与后续破坏分开。爆炸无方块变化时无破坏明细，不能凭空推断红石源的操作者 |
| `piston` | 活塞推拉、推毁时的来源与目标格状态 | 使用移动占位实体的目标状态。设备为执行者，不把活塞伸缩追溯到最近玩家 |
| `interact`、`tool`、`harvest`、`fertilize` | 拉杆、按钮、门、栅栏门、红石元件、耕地、去皮、剪切、浆果采收、骨粉施肥等 | 限原版道具和原版目标服务端交互中产生的状态变化。通常只记所点的格，未跟踪延迟执行、后续复位与完整红石传播 |
| `sign` | 告示牌正背面、修改的行、颜色、发光和上蜡状态 | 取过滤后可见文本，每行至多 384 字符，不导出点击指令 |
| `block_data` | 玩家编辑指令方块、拼图方块、结构方块，`/data` 修改方块实体，以及讲台、唱片机、书架、陶罐、蜂巢、刷怪笼和营火等交互 | 比较顶层字段。数值保存前后值，字符串及复合数据只记字段变化，不保存私有 NBT、命令文本或完整背包。不会轮询所有方块实体 |
| `command` | 真实玩家成功执行的已识别写入命令，如 `/give`、`/fill`、`/time set`、`/data merge` | 只存白名单命令和已知子命令，不存参数。查询、未知命令、控制台、命令方块未纳入玩家指令日志，范围见[命令分类](src/main/java/cn/qwaecd/worldscribe/capture/CommandAudit.java) |
| `entity_place` | 船、矿车、画、物品展示框、盔甲架、末影水晶、刷怪蛋及生物桶对应的实体 | 必须在匹配玩家使用期间实际加入世界，记录种类、UUID 和位置，不记录自然刷怪 |
| `entity_death` | 走原版死亡路径的生物与玩家、死因和可识别的伤害来源 | 被取消的死亡、普通受伤和仅移除实体均不记为死亡。测试命令产生的有来源伤害不证明玩家亲手攻击 |
| `fire_spread`、`sponge`、`dispense` | 原版火焰蔓延与烧毁、海绵吸水、发射器或投掷器工作时的库存及格位变化 | 不记录火焰年龄变化。发射器按物品 ID 比较净量，不含仅改变物品组件的操作 |

### 查询及运行

可按玩家、类型、来源、标签、时间和位置过滤。以下命令供控制台或有权限的在线玩家使用。

```text
/worldscribe recent type=worldscribe:container
/worldscribe recent source=create tag=worldscribe:block_setting
/worldscribe recent type=ws_aeronautics:assemble
/worldscribe at 11 -60 12
/worldscribe show worldscribe <事件ID>
```

在 `config/worldscribe.properties` 里可用 `disabledActions=worldscribe:fire_spread,worldscribe:piston` 等逗号分隔的完整类型名停用本轮新增的指定主包事件写入，重启生效。此项不改变已有的放置、破坏和附属开关。启用航空学附属后，`config/ws_aeronautics-server.toml` 的 `trailIntervalSeconds=0` 只关闭额外航迹观察，不影响稳定局部位置或 `recordWorldSample`。轮询间隔为正时只比较已加载船体的固定参考格，两次整数世界格不同才写入。

大范围环境变化只在指定调用内收集，限制为 4096 个候选格。超限跳过并告警，超过 256 条事实的变化按同一关联 ID 拆成多个事件，各自独立受理。积压和拒绝由 `/worldscribe status` 核对。尚未做生产服吞吐和留存测量。
