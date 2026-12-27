# WorldScribe · Create 操作审计

独立 NeoForge 服务端附属 `ws_create`。本附属按 Create `6.0.10-280` 的服务端完成点采集，写入来源均为 `create`。空间由主包解析，可选装 Sable 定位附属。打开界面、只读查看、复制设置和重复设置同值均不产生日志。

## 操作范围

下表列出已接入的服务端路径和限制。各项的游戏内实测范围见[验收记录](../../AUDIT_ACCEPTANCE.md)。一个事件可以包含多格或多字段，展开后可逐项核对。

| 入口 | 事件类型 | 记录内容 |
|---|---|---|
| 扳手旋转、漏斗方向、传送带漏斗形状 | `ws_create:wrench` | 等待 NeoForge 交互和回滚处理结束，对比被点击格的实际方块状态 |
| 潜行扳手拆卸 | `worldscribe:block_break` | 确认原方块已变为空气或其原有流体，保留拆卸前的位置。仅记录被点击格 |
| 无线红石终端 | `ws_create:configure` | 收发模式、有序的两个频率槽及染色。信号强度波动不触发记录 |
| 设备上的过滤器 | `ws_create:configure` | 物品、名单及允许或拒绝模式、组件匹配开关、属性条件、包裹地址、数量和上限或精确模式。黄铜隧道按面区分 |
| 风车、动力和钟表轴承，动力臂，黄铜隧道 | `ws_create:configure` | 读取选项枚举，覆盖调节面板和剪贴板粘贴。黄铜隧道同步修改的同组格位合并为一个事件 |
| 动力臂端点 | `ws_create:configure` | 收到玩家的设置包后，等 Create 实际解析端点，再记录有效输入、输出相对于臂的有序偏移。被覆盖的请求和读档初始化忽略 |
| 机械手设置 | `ws_create:configure` | 操作模式、玩家换手前后的物品与数量 |
| 超级胶 | `ws_create:glue`、`ws_create:unglue` | 玩家选区或副手放置时新增的胶水实体、移除包实际移除的实体。记录 UUID 和选区两端格，不遍历选区内部 |
| 移动结构 | `ws_create:assemble`、`ws_create:disassemble` | 从世界移走方块并初始化新结构实体、结构拆回世界。记录锚点、结构类型、实体 UUID 和结构方块数。没有可证实的直接玩家时保留执行者未知 |
| 机械手、固定及移动钻头等破坏器 | `ws_create:deployer`、`ws_create:machine_break` | 机器操作目标格的前后状态。执行者为机器及其位置，不使用假玩家 UUID 或推测物主 |
| 车站组装与拆卸列车 | `ws_create:train_assemble`、`ws_create:train_disassemble` | 经车站设置包确认到站列车和全局列车索引变化。按车站格位查询并核对列车 UUID。同次车站配置变化并入该事件，排除车厢重复计入移动结构 |
| 列车和车站设置 | `ws_create:train_edit`、`ws_create:station_edit` | 列车名称、图标、地图颜色和车站名称、车门控制、装配模式。列车编辑包只有全局 UUID，可按玩家或类型检索 |

**边界**　只跟踪上述路径中能确认的变化。机器作业限被操作的主格，不含实体攻击、机器内部物品搬运、临近连锁变化和不改变方块状态的刷石机优化。结构装拆不枚举每个成员，不跟踪移动轨迹。过滤器记录安装到设备上的设置，每份列表最多读取前 32 项，不保存完整物品组件和嵌套物品栏。手持过滤器自身的编辑窗口、第三方直接改字段、列车时刻表和电脑接口不在这些入口内。审计异常跳过并告警，游戏操作不会重试。受主包单事件 256 条事实限制，动力臂输入、输出各限 128 点。

## 调速

在线玩家通过调速界面和剪贴板实际改变的设置，保留符号和限幅后的值。

| 方块 | 类型 | 读取值 |
|---|---|---|
| 转速控制器 | `ws_create:target_speed@1` | `targetSpeed.getValue()` |
| 创造马达 | `ws_create:motor_speed@1` | `generatedSpeed.getValue()` |

两类事件均使用 `source=create`、`tag=worldscribe:block_setting`，单位为 RPM。只读设定，忽略实际转速波动、假玩家、直接 `setValue` 写入和未改值的交互。不记录触发渠道。能把真实玩家对象传给该设置方法的第三方代码，也可能触发同类记录。[采集边界与候选操作](../../AUDIT_CREATE_COMPAT.md)

## 构建与部署

JDK 21，在 WorldScribe 根目录运行。已有 P5 主包时可跳过主包构建。

```powershell
.\gradlew.bat --version
.\gradlew.bat jar
.\gradlew.bat -p compat/create build
```

也可以通过 `-PworldscribeJar=D:/path/to/worldscribe.jar` 指定已构建的主包。相对路径以 `compat/create` 为基准。此独立构建不加入根项目。运行 `generatePomFileForAddonPublication generateMetadataFileForAddonPublication` 可检查发布元数据。

在 Minecraft 1.21.1、NeoForge 21.1.268 专服安装下列三个 JAR。

- WorldScribe P5 主包 `worldscribe-1.0.0.jar`。P4 的同版本号 JAR 缺少接口，见[验收记录](../../AUDIT_ACCEPTANCE.md#c1)中的校验值。
- 自服 Create 完整包 `create-1.21.1-6.0.10-280.jar`，加载器显示 `6.0.10`。无需单独放入开发用 `slim`、Ponder、Registrate 或 Flywheel。
- 本工程产物 `compat/create/build/libs/worldscribe-create-0.1.0.jar`。客户端需要 Create，无需此附属。地面审计无需 Sable、航空学或定位附属。

启动日志应包含 `WorldScribe registered addons [ws_create]` 和 `WorldScribe READY`。其他附属同时启用时按完整注册列表核对。有权玩家或真实服务端控制台可用 `/worldscribe at 10 -59 10 source=create tag=worldscribe:block_setting` 查点，再用 `/worldscribe show ws_create <事件ID>` 展开。停服后可单独移除此附属，旧事件仍可读。移除 Create 前也要移除此附属。

## 新增操作的 MC-Test 核对方法

按 [AGENTS.md](../../AGENTS.md) 使用独立、已获授权的测试服。让非 OP 生存玩家实际完成操作。检查双端方块、配置和实体实值，待 `pending=0` 时用真实控制台核对 `worldscribe recent source=create`。每条记录通过 `worldscribe show ws_create <ID>` 核对目标及执行者。以下是测试步骤和预期。

1. 放置一个 X 轴传动杆，交给玩家扳手，使用扳手转到 Y 轴，随后潜行拆走。该格应依次得到一次扳手调整和一次破坏，后者来自 `ws_create`。取消一次拆卸应无新增。
2. 玩家设置无线红石终端频率，再切换收发。一次只应有一个事件。用非交互方式让信号强度变化，检查没有新增。给黄铜漏斗安装过滤器、调数量、复制和粘贴，对比两次相同粘贴。
3. 调整轴承方向以及连接的黄铜隧道分配模式，分别从目标格查询。设置一台动力臂的输入、输出，并确认有效端点。重新加载区块不应重写配置。
4. 用超级胶粘贴一组方块再移除。比较两次实体 UUID 与选区。启动并停下可装配的轴承结构，核对锚点与装拆顺序。等待结构运行期间不应生成周期性事件。
5. 放置 `create:deployer[facing=east,axis_along_first=false]`，东面两格放地面拉杆，北侧相邻放 `create:creative_motor[facing=south]`，从 Z 轴供能。核实拉杆确实切换，随后移除电机。另让钻头破坏方块。检查两者直接执行者种类均为 `machine`，空转时不应新增。
6. 在有效车站组装列车，重命名并更换图标，最后拆卸。确认全局列车 UUID 一致，失败的装配无新增列车事件。关闭客户端连接，确认无人后保存停服。

## 复现 MC-Test 的 9 条调速记录

遵循[项目测试约定](../../AGENTS.md)，只使用独立测试存档和已授权的测试服。根项目的 MC-Test 任务已提供主包。仅在两端的测试运行环境各加一份生产 Create 完整包，并只在专服加一份本附属。可放在各自的测试 `mods` 目录中，启用前先排除重复加载。不要把依赖加入根构建。

1. 使用新的超平坦存档，出生点保护为 0。备份测试服 Create 配置，设置 `kinetics.maxRotationSpeed=64`，确认已生效后再初始化方块。用 `mc_server_players` 获取非 OP 玩家 UUID。
2. 在主世界用 `mc_server_command` 让玩家站在 `(10.5, -60, 13.5)`，并用 `setblock` 布置三个目标。它们的 `y=-59, z=10`。`x=10` 是 `create:rotation_speed_controller[axis=x]`，`x=12` 和 `x=8` 分别是 `create:creative_motor[facing=east]` 和 `create:creative_motor[facing=west]`。初值均为 16。
3. 空手瞄准南面调速区域，长按 `use` 打开 `ValueSettingsScreen`。通过 `mc_snapshot` 和 `mc_screenshot` 确认界面与档位，再用右键确认并释放 `use`。先取消一次，再按下表顺序操作。每步用 `mc_server_block` 和 `mc_block(source="client")` 核对方块、朝向和 `ScrollValue`。每轮等待提交排空后查点。

| 目标 | 按顺序执行 | 期望新增 |
|---|---|---|
| 控制器 | 64、−64、128、128、64 | 3 条，最后一次实际变化为 −64 → 64 |
| 朝东马达、朝西马达 | 各选 64、−64 | 各 2 条，朝西也按设定符号 |
| 剪贴板 | 右键复制控制器，左键粘贴到朝东马达两次 | 1 条，马达 −64 → 64 |
| 剪贴板 | 右键复制朝西马达，左键粘贴到控制器两次 | 1 条，控制器 64 → −64 |

4. 断开客户端、确认无人后停服。以下命令从根目录运行，传入该测试存档的 `worldscribe` 目录和实际 UUID。脚本只读，要求这个存档恰有上述九条记录。
5. 保留 Create，卸载审计附属后重启同一存档，按原事件键和格位查询。停服后再运行一次脚本。还原临时配置和测试模组，保留客户端及测试存档。

```powershell
python tools/acceptance/check_c1.py build/mctest-server/ws-c1-280/worldscribe 380df991-f603-344c-a090-369bad2a924a
```
