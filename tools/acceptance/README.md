# WorldScribe P0 至 P4 验收

这里的工具只用于可丢弃的本机测试服。玩家脚本会在主世界原点附近覆盖方块和修改物品，夹具会执行取消、撤权、断开测试连接等操作。不要在已有玩家存档运行。夹具和测试客户端都不随主包发布。

## 准备环境

1. 用 JDK 21 在项目根目录执行 `.\gradlew.bat build`。单元测试在根工程与 `:audit` 下分别运行，`compileConsumer` 只用正式主包编译消费方。另用 `python tools/acceptance/verify_jar.py build/libs/worldscribe-1.0.0.jar` 从独立临时目录检验契约、依赖和附属 JAR。
2. 在 `temp/validation/production` 用官方安装器安装 NeoForge 21.1.268 独立服。服务端遵循 Minecraft EULA。测试仅绑定 `127.0.0.1:28547`，关闭 RCON 与查询，离线测试客户端需要 `online-mode=false`、`enforce-secure-profile=false`。不得对外开放这个测试实例。
3. 使用 `level-type=minecraft:flat`、种子 23677、和平难度，关闭结构生成，视距和模拟距离均为 3，出生点保护半径设为 0。开服参数使用 `-Xms512M -Xmx2G` 与 `nogui`。确认日志显示监听地址为回环地址。
4. 项目根目录执行 `npm.cmd install --prefix temp/validation --ignore-scripts --no-audit --no-fund mineflayer@4.39.1`。启动 `player.cjs` 后等到 `READY`，在服务端控制台执行 `op AuditTester`。测试玩家使用离线 UUID `907d09e9-22af-3d54-860c-f06460b51434`。
5. 在玩家终端输入 `run` 准备平台，核对成功后输入 `quit`，服务端 `stop`。复制停服后的干净世界作为后续所有测试的起点。每次对比从这份副本恢复到新目录，配套使用相同的 `ops.json` 和配置。只有验证重启时继续使用上一轮存档。

在项目根目录按以下方式启动测试客户端。终端也接受以斜线开头的原版命令。

```powershell
$env:NODE_PATH = (Resolve-Path temp/validation/node_modules).Path
node tools/acceptance/player.cjs
```

## 对照步骤

| 组合 | 操作与通过条件 |
|---|---|
| 无审计 | 等待服务端就绪，预热至少 10 秒。控制台 `tick query` 保存最近 100 tick 分位数，同时记录进程内存、CPU 和采样范围。客户端输入 `run` 等到 `PASS` |
| 只装主包 | 同一套客户端步骤。生存在 `1 65 -2` 放置并挖掉泥土，创造在 `-1 65 -2` 放置并打破玻璃，再在 `0 65 -2` 放一扇门。5 条事件、6 条事实、0 条投影样本。下半门和上半门 `0 66 -2` 返回同一事件键 |
| 只装测试夹具 | 按[夹具说明](fixture/README.md)执行一轮。核对操作返回值、世界实值和 tick。夹具可以不安装 WorldScribe 独立运行 `wsfixture` |
| 主包及夹具 | 从干净副本开始。执行 `wsfixture AuditTester`，等提交后查点并检查数据库。可临时把 `batchWaitMs` 设为 5000，再次执行后立刻输入 `worldscribe status` 和 `stop`。确认关服前有积压，关服后待提交数为零。重启查原事件 |
| 权限变化 | 先用玩家查一条已知记录，在控制台执行 `wsgate revoke AuditTester`。夹具以玩家身份发起查询，同一回调内撤权。玩家端不应收到这页内容，再次输入查询被拒绝。恢复 OP 后用 `wsgate disconnect AuditTester` 验证断开连接，也不得投递到新连接 |
| 无法打开历史库 | 只在停服后的单独副本中将 SQLite `user_version` 改为不支持的版本，例如 99。开服应告警，`worldscribe status` 显示不可用，查询不返回历史，原库版本和内容保持不变 |

`check_history.py` 以只读方式按操作顺序、玩家 UUID、动作、事件键、坐标、真实前后值核对指定的独立测试库。示例中的两个库均各运行了三轮。按实际执行次数调整 `--runs`，验证过程中不要混入其他操作。

```powershell
python tools/acceptance/check_history.py temp/validation/production/audit-world/worldscribe --runs 3
python tools/acceptance/check_history.py temp/validation/production/fixture-world/worldscribe --fixture --runs 3
python tools/acceptance/layouts.py
```

最后一项只比较两种逻辑布局在相同合成数据上的写入行数、库页和查询计划。实际 SQLite JDBC 的外键、回滚、幂等、迁移、权限和索引由 `:audit:test` 另验。
