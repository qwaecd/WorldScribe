# WorldScribe 开发与测试

根项目是 Minecraft 1.21.1 的 NeoForge 模组 `worldscribe`，`:audit` 是纯 Java 审计核心。运行任务都在根项目。使用 JDK 21 和仓库的 Gradle Wrapper，先用 `.\gradlew.bat --version` 核实 JVM。版本见 [gradle.properties](gradle.properties) 和 [build.gradle](build.gradle)。

## 记录功能与文档同步

- [记录范围总览](docs/README.md) 是服主查询现有功能的入口。原版操作写在 [vanilla.md](docs/vanilla.md)，模组操作按所属模组写在 [Create](docs/create.md)、[Sable](docs/sable.md)、[Simulated](docs/simulated.md) 和 [航空学](docs/aeronautics.md) 各页。接入新模组时新增 `docs/<模组ID>.md` 并补上总览链接。
- 主包或附属新增、修改、移除记录功能时，**在同一次变更中更新对应页面**。即使只增加一个支持的方块、复用已有事件类型，或只改了归因、定位、字段、开关及默认值，也要同步。涉及多个模组时检查所有受影响页面和总览。
- 从服主角度写清触发条件、完整事件类型键、记录的实际内容和单位、执行者、位置、所需附属、默认开关与不记录的边界。只写已经实现的行为，区分只读操作与实际修改。交付前对照采集逻辑和类型注册检查覆盖范围，核对示例命令及相对链接。
- 专项验收报告、复现过程、截图和日志放在 Git 忽略的 `temp/` 下，不在根目录或 `docs/` 新建此类文档。可复用的脚本、夹具及用法留在 `tools/acceptance/`。仓库内的文档不依赖本机临时文件。

## 选用测试环境

| 要验证的行为 | 入口 |
| --- | --- |
| 核心、SQLite、配置、捕获与命令逻辑 | `.\gradlew.bat :test :audit:test` |
| 构建、JUnit 与独立消费方编译 | `.\gradlew.bat build`，必要时再运行 `python tools/acceptance/verify_jar.py build/libs/worldscribe-1.0.0.jar`，随版本调整包名 |
| 原生 Java GameTest | `.\gradlew.bat runGameTestServer`，检查实际用例数和日志 |
| GUI、按键、普通交互、单人查点 | `.\gradlew.bat runClient`，用唯一名称新建创造超平坦测试世界 |
| 网络、多人、权限、双端同步、专服启停与持久化 | 另开终端执行 `.\gradlew.bat runMcTestServer`，用开发客户端连接 |

单人结果只覆盖集成服。正式包、取消事件和撤权等专项检查另见 [测试工具说明](tools/acceptance/README.md)。夹具、Mineflayer 和 MC-Test 各用独立存档，禁止在用户世界执行这些脚本。

## 启动与隔离

- 在受信任的项目根目录使用 [.codex/config.toml](.codex/config.toml)，需要 Node.js 22+、npm 和 npx。用 `codex mcp get mctest --json` 检查。会话未刷新时可重开项目会话，或按项目配置通过标准 MCP stdio 调用。
- 只有 `runClient` 和 `runMcTestServer` 使用 `mcTest` SourceSet。它们通过类路径发现构建好的主 JAR，含 `:audit` 和内嵌 SQLite。不要同时加载 `sourceSets.main.output` 或在 `mods/` 放置副本。MC-Test 只放在 `mcTestRuntimeOnly`，不进入普通 `runServer`、GameTest、数据生成、发布 JAR 或 POM。
- 专服独用 `build/mctest-server/` 下的世界、配置、玩家数据、日志及 `eula.txt`。只在用户明确授权后接受该实例的 EULA。构建脚本不代为接受。`clean` 会删除此目录，运行中或需保留记录时不要清理它。
- 专服开发模式会跳过身份验证，并可能关闭白名单。只允许回环监听。启动任务校正 `server.properties` 的 IP 和端口，禁用自动 OP。游戏地址为 `127.0.0.1:25566`，专服控制端口为 `25598`，客户端控制端口为 `25599`。不要将测试配置复制到普通服。
- 先用 `mc_clients`、`mc_status` 或 `mc_server_status` 确认实例归属。启动后用 `mc_wait_ready` 或 `mc_server_wait_ready` 等待，检查 `ready`、版本、`gameDir`（客户端为本项目 `run/`）、`mods` 中的 `worldscribe` 和 `mctest`。即使就绪也要用 `mc_snapshot` 排除加载错误页。专服须核实监听地址和 `WorldScribe READY`，再用 `mc_connect` 显式传入游戏地址。等待玩家上线后再过至少 10 tick，用 `mc_server_players` 确认身份及 `op=false`。

## 客户端生命周期与后台操作

- 默认复用本项目已加载待测版本的客户端，避免重复启动。需保留时用独立终端或独立后台进程启动 Wrapper 并保持运行。MCP 会跟踪自己启动的实例，退出时可能一并关闭它们。
- 仅临时实例可用 `mc_launch {"loader":"neoforge","task":"runClient"}` 或 `mc_server_launch {"loader":"neoforge","task":"runMcTestServer"}`。显式传 `task`，本仓库没有 `:neoforge` 模块。若工作目录不在根项目，传 `projectDir`。
- 切换场景时用 `mc_world_leave` 保存并退出自己的测试世界或断开测试连接。重新加载 Java 代码时只重启受影响的实例。只改服务端且无需客户端重载时保留客户端，重启测试服再连接。除代码重载、用户要求、必要重置或不可恢复异常外不关闭客户端。未经授权不得关闭或重启用户实例，也不得退出用户正在使用的世界。
- 启动游戏前提醒用户窗口可能短暂获得焦点。只通过 MC-Test 内部接口操作，不向桌面发送键鼠事件、不主动切前台、不依赖桌面截图。用 `mc_snapshot` 读界面，视觉效果用 `mc_screenshot` 并查看实际画面。单人检查失焦暂停和 tick 是否推进，不能只凭 `windowFocused` 判断前台状态。
- 鼠标测试尽量让窗口在后台保持非最小化。最小化时命令、按键、移动、方块交互、槽位操作和截图通常可用，但 `mc_click`、`mc_click_widget`、`mc_hover` 可能失效。不同环境须重新验证。

## 断言与收尾

- 每次操作比较前后实值。放置和挖掘后用 `mc_block` 查 ID 及属性，移动后用 `mc_player` 查坐标，按钮和按键后确认界面变化，`mc_click_slot` 后复查槽位、数量及手持栈。工具返回成功不能替代断言。
- 优先用 `mc_wait_for`、`mc_server_wait_for` 或时间控制等待条件。单人用 `mc_time_status`，联机用 `mc_server_time_status`。切屏后的首张截图可能还是上一帧，等画面稳定后再取图。
- 专服用同一维度和坐标比较 `mc_server_block` 和 `mc_block`（`source="client"`）。客户端方块 NBT 可能显示空容器，须将服务端 NBT 与已打开容器的客户端快照对照。
- 用 `mc_server_command` 布置场景，普通玩家执行受测操作。用 `mc_use_on` 和 `mc_break_block` 触发玩家审计，不能用 `setblock` 代替。WorldScribe 只允许真实控制台或有权限的在线玩家读历史。MC-Test 的命令输出代理可能被拒绝，不要为测试放宽权限。
- 审计异步提交。由有权的命令来源检查 `/worldscribe status full` 的 `committed` 增量、`containerClicks=0`、`pending=0` 和失败计数，再用 `/worldscribe at x y z` 核对玩家名和动作。玩家聊天用悬停核对 UUID、事件 ID 和完整时间，点击记录并悬停在明细上核对原始前后值。测试查点模式时核对左右键筛选和双端状态，退出后确认能恢复正常操作。双格门上下应返回同一事件 ID。也可在停服后只读核对`config/worldscribe-common.toml` 的 `[storage]` 指定目录下的 `scope` 和 `events.db`（默认为存档下的 `worldscribe/`）。检查关服排空及重启后的历史时使用同一测试存档。
- 释放按住的键，恢复临时权限、配置、游戏规则、冻结与锁步状态。临时专服先断开测试客户端，确认无其他玩家后用 `mc_server_stop` 保存停服。默认保留客户端和测试存档，禁止在结束或 `finally` 中自动调用 `mc_quit` 或 `mc_close_all`。
- 失败时检查 `run/logs/latest.log`、`build/mctest-server/logs/latest.log` 和各自的 `crash-reports/`。原生 GameTest 还需核对模组加载日志和实际执行的用例数，零用例或仅进程成功都不能算测试通过。报告要写明环境、步骤、预期与实测、未覆盖项、客户端是否保留及所在界面或世界、专服状态和证据路径。
