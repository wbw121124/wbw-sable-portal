# ADR-0004: 构建网络环境与镜像策略

- 状态：已接受（2026-12-26）
- 决策人：wbw121124

## 背景（本机网络状况实测）

| 现象 | 影响 |
|---|---|
| `maven.neoforged.net` DNS 污染（解析到假 IP）**且** 真实 IP 被 SNI 阻断 | NeoGradle 插件与 NeoForge 工具链无法下载，构建完全无法进行 |
| `maven.tterrag.com` DNS 污染 | 仓库解析超时 |
| `github.com` 被本机 Steam++/Watt Toolkit 加速器中间人拦截（自签 CA 进 Windows 证书库） | Java（cacerts）、curl（OpenSSL bundle）、git（OpenSSL）均报证书错误 |
| `services.gradle.org` → 重定向 `github.com` | Gradle wrapper 下载失败 |

## 决策

1. **NeoForged 仓库可覆盖**：`settings.gradle` 与 `build.gradle` 通过
   `neoforged_maven_url` Gradle 属性重定向 NeoForged maven；
   **默认值仍是官方 `https://maven.neoforged.net/releases`**（CI 不受影响）。
   本机在 `~/.gradle/gradle.properties`（`C:\Users\wbw\.gradle\gradle.properties`，
   不入库）中设为镜像 `https://neoforged.forgecdn.net/releases`。
2. **移除 `maven.tterrag.com` 仓库**：所有依赖均由 Modrinth/CurseMaven/Central 提供，
   实测该仓库不可达且无必需构件。
3. **Java 信任 Windows 根证书库**：用户级 `org.gradle.jvmargs` 追加
   `-Djavax.net.ssl.trustStoreType=Windows-ROOT`（同样不入库，避免 Linux CI 失效）。
4. **git 信任链**：`~/.git-ca-bundle.crt` = MSYS 默认 CA bundle + SteamTools 证书，
   通过 `git config --global http.sslCAInfo` 指定；凭据经 Windows 凭据库导出到
   MSYS HOME（`F:\msys64\home\.git-credentials`，LF 行尾）配合 `credential.helper=store`。
5. **删除死依赖 `maven.modrinth:stitch:4.0.1`**：Modrinth 项目已 404，源码无任何引用。

## 后果

- 本地构建依赖第三方镜像 `neoforged.forgecdn.net`（供应链注意：如可直连官方
  应移除本地覆盖；构件完整性依赖镜像方）。
- CI（GitHub Actions）走官方仓库与默认配置，不受本机网络影响。
- 上述本机级配置全部位于用户目录，不进入版本库。
