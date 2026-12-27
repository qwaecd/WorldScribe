# WorldScribe · Create 操作审计

独立 NeoForge 服务端附属 `ws_create`，针对 Create `6.0.10-280`。操作类型、记录字段、查点示例和限制见 [Create 记录范围](../../docs/create.md)。船上设备可搭配 [Sable 定位](../sable/README.md)。调速接入依据见[设计文档](../../AUDIT_CREATE_COMPAT.md)。

## 构建与部署

JDK 21，在 WorldScribe 根目录运行。已有包含附属 API 的主包时可跳过主包构建。

```powershell
.\gradlew.bat --version
.\gradlew.bat jar
.\gradlew.bat -p compat/create build
```

也可以通过 `-PworldscribeJar=D:/path/to/worldscribe.jar` 指定已构建的主包。相对路径以 `compat/create` 为基准。此独立构建不加入根项目。运行 `generatePomFileForAddonPublication generateMetadataFileForAddonPublication` 可检查发布元数据。

在 Minecraft 1.21.1、NeoForge 21.1.268 专服安装下列三个 JAR。

- WorldScribe 主包 `worldscribe-1.0.0.jar`。请使用含附属 API 的构建，早期 P4 同版本号构建缺少该接口。
- 自服 Create 完整包 `create-1.21.1-6.0.10-280.jar`，加载器显示 `6.0.10`。无需单独放入开发用 `slim`、Ponder、Registrate 或 Flywheel。
- 本工程产物 `compat/create/build/libs/worldscribe-create-0.1.0.jar`。客户端需要 Create，无需此附属。地面审计无需 Sable、航空学或定位附属。

启动日志应包含 `WorldScribe registered addons [ws_create]` 和 `WorldScribe READY`。其他附属同时启用时按完整注册列表核对。有权玩家或真实服务端控制台可用 `/worldscribe at 10 -59 10 source=create tag=worldscribe:block_setting` 查点，再用 `/worldscribe show ws_create <事件ID>` 展开。停服后可单独移除此附属，旧事件仍可读。移除 Create 前也要移除此附属。
