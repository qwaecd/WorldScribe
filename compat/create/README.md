# WorldScribe · Create 调速审计

独立 NeoForge 附属 `ws_create`。在服务端记录在线玩家通过调速界面和剪贴板实际改变的设置，包含符号和限幅后的值。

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

## 复现 MC-Test 的 9 条玩家记录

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
