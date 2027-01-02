# WorldScribe

WorldScribe 是 Minecraft 1.21.1 的 NeoForge 服务端审计模组。管理员可以按方块位置、玩家、时间或操作类型查询历史，追查谁从箱子里取走了物品、哪台机器破坏了方块，或谁改动了飞船上的设备。

[记录范围与查询命令](docs/README.md) · [安装说明](#安装) · [运维手册](docs/operations.md)

## 能查到什么

- **原版操作**　查询方块放置与破坏、容器存取、合成与交易、告示牌编辑、生物死亡、爆炸和红石设备造成的变化。[查看原版记录范围](docs/vanilla.md)
- **机械动力**　追查转速控制器和创造马达的设定值、过滤器和设备配置，以及机械钻头作业、移动结构和列车相关操作。[查看 Create 记录范围](docs/create.md)
- **移动空间**　船移动或旋转后，仍能查到船上同一格的历史。开启事发地采样后，也能按操作发生时的世界坐标查询。[查看 Sable 定位与船体记录](docs/sable.md)
- **机械动力：航空学**　查询船体装拆、方向盘和油门操作，以及热空气、蒸汽和螺旋桨推力设置的变化。[查看 Simulated 操作](docs/simulated.md) · [查看航空学设备](docs/aeronautics.md)

记录会区分玩家和自动作业的设备。无法确认执行者时显示未知。**只读操作不记录**，例如打开箱子查看物品、浏览设置面板或预览配方。

## 主模组与附属模组

**主模组可以单独使用**，提供原版操作记录、历史存储和查询命令。三个附属模组分别提供独立的 JAR，按服务器需要选装。也可以编写[自己的附属模组](examples/p5/README.md)，为其他方块接入操作记录，并使用同一套命令查询。

| 组件 | 服务端 JAR | 安装要求 |
| --- | --- | --- |
| WorldScribe 主模组 `worldscribe` | `worldscribe-1.0.0.jar` | 无需额外模组 |
| [Create 操作审计](compat/create/README.md) `ws_create` | `worldscribe-create-0.1.0.jar` | 主模组、Create 6.0.10-280 |
| [Sable 移动空间定位](compat/sable/README.md) `ws_sable` | `worldscribe-sable-0.1.0.jar` | 主模组、Sable 2.0.7 |
| [航空学操作审计](compat/aeronautics/README.md) `ws_aeronautics` | `worldscribe-aeronautics-0.1.0.jar` | 主模组、`ws_sable`、Sable 2.0.7、Create 6.0.10-280、Create: Aeronautics 1.3.3（内含 Simulated 1.3.3） |

例如，要查**船上的转速控制器被谁调过**，安装主模组、`ws_create` 和 `ws_sable` 即可。要同时查船体装拆和飞行操控，再加装 `ws_aeronautics`。航空学附属不包含 Create 操作审计。

## 安装

**完整航空学环境可直接安装一个包。** 在仓库根目录使用 JDK 21 运行 `.\gradlew.bat bundleJar`，将 `build/libs/worldscribe-1.0.0-bundle.jar` 放入服务端 `mods/`。合包包含上表四个审计组件和 SQLite 驱动，仍需安装表中对应版本的游戏模组及其前置。不要同时安装合包和其中任一分包。

只需要部分功能时，按上表选装分包。普通 `.\gradlew.bat build` 仍可独立构建主包。

适用环境为 **Minecraft 1.21.1、NeoForge 21.1.269、Java 21**。

1. 停止服务器，将合包或选定的分包放入服务端的 `mods/` 目录。连接专服的玩家无需安装 WorldScribe 或其审计附属。Create、Sable 等游戏模组仍需按各自要求安装。
2. 首次启动会生成 `config/worldscribe-common.toml`。使用 Sable 的服务器建议在开服前按下方示例配置，已有文件时修改同名节，重启生效。普通服务器可跳过此步。

   ```toml
   [locations]
   requiredResolvers = ["ws_sable:plot_center_v1"]
   recordWorldSample = false
   ```

   配置必需定位器后，若漏装 `ws_sable`，全服实时方块定位会暂停，包括地面方块。仅按船上同一格查历史时，保留 `recordWorldSample = false` 即可。需要按事发地查询时改为 `true` 并重启，旧记录不会补填位置。

3. 启动服务器，确认日志出现 `WorldScribe READY`。在控制台执行 `worldscribe status full` 检查服务状态。使用 Sable 时，确认 `resolvers` 中包含 `ws_sable:plot_center_v1`。

## 查询示例

默认允许服务端控制台和权限等级至少为 2 的在线玩家查询。游戏内输入 `/worldscribe` 打开聊天菜单。无需在客户端安装 WorldScribe，命令和筛选条件支持 Tab 补全。

输入 `/ws i` 切换查点模式。**左键**查方块的放置与破坏，**右键**查容器存取、开关门和设备设置。潜行点击方块的一个面可以查相邻的空位。点击聊天里的「退出查点」恢复正常操作。

每条记录从玩家或来源开始，依次显示动作、对象和相对时间，例如 `Alex  放入  钻石 ×7  5min`。打开聊天后，悬停可看完整时间、UUID 和事件 ID，点击可看详情。

同一玩家连续从箱子里取走多组物品，默认在 1 秒内[按物品合计数量](docs/vanilla.md#连续存取如何合并)。取出和放回分开显示。需要逐次记录时，可在服务端 `config/worldscribe-common.toml` 的 `[capture]` 中设置 `containerAggregationMs = 0` 并重启。

| 想查什么 | 命令 |
| --- | --- |
| 某个箱子的物品存取 | `/worldscribe at 11 64 12 type=worldscribe:container` |
| Alex 最近破坏的方块 | `/worldscribe recent player=Alex type=worldscribe:block_break limit=10` |
| 最近调整过的 Create 设备 | `/worldscribe recent source=create tag=worldscribe:block_setting` |
| 展开一条记录的全部明细 | `/worldscribe show <提交方> <事件ID>` |

历史默认保存在存档下的 `worldscribe/events.db`，无需另装数据库。可在 `[storage]` 中修改 `databaseDirectory` 指定存档相对目录或绝对目录，切换目录不会迁移历史。更多筛选条件、权限与记录开关见[记录范围总览](docs/README.md)，备份和恢复步骤见[运维手册](docs/operations.md)。

## 许可证

Copyright © 2026 qwaecd

WorldScribe 采用 [LGPL-3.0-or-later](LICENSE) 许可，可选择 GNU LGPL 第 3 版或后续版本。完整条款见 [GNU LGPLv3](COPYING.LESSER) 和 [GNU GPLv3](COPYING)。第三方组件保留各自的许可证。
