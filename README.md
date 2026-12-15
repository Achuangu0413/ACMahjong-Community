# ACMahjong Community 1.0.1 · 3D 麻将社区版

> **免费使用 · 源码公开 · 严禁商用**
> 仅供个人娱乐、学习和非营利服务器使用。禁止转卖、收费整合、付费代装及营利服使用，即使麻将本身免费也不例外。禁止赌博、投注或兑现。免费转载或修改后分享时，须保留署名、[完整许可](LICENSE)并注明修改内容。未经书面许可不得商用。

在 Minecraft 里摆一张麻将桌，约朋友入座，空座由机器人补齐。桌主可选 1～32 局，玩家可以查看听牌提示、切换自动胡牌和托管，掉线后可回座继续。

**正式版 1.0.1** · [下载安装包](https://github.com/Achuangu0413/ACMahjong-Community/releases/download/v1.0.1/ACMahjong-Community-NC-1.0.1.zip) · [更新说明](CHANGELOG.md)

**从 1.0.0 升级请同步更新 CraftEngine 资源并重新生成资源包**，以加载绛红沙发和新贴图。Paper 1.21.8-60 与 26.3-277 使用 Java 25、CraftEngine 26.11-SNAPSHOT 分别完成四种玩法共 8 桌局的服务端自动测试。欢迎通过 Issues 提交版本、玩法、复现步骤和脱敏日志。

## 玩法

福州麻将、广州鸡平胡、四川血战到底和血流成河。无需 Key、授权文件或验证服务。仅限非商业使用，允许学习、修改及按随附 LICENSE 免费分享，禁止商用和营利服使用，第三方依赖请自行安装。

## 安装

GitHub 的 Download ZIP 是源码，需先按下方说明构建。已有编译安装包的服主可直接按本节安装。

1. 先在独立 Paper 服务器安装 CraftEngine。构建基线为 Paper 1.21.8-60 和 CraftEngine 26.11-SNAPSHOT。
2. 正常停服。已有服务器先备份旧 JAR、plugins/ACMahjong 和 CraftEngine 资源。进行中的牌局不随停服保存。
3. 将安装包的 plugins 目录合并到服务器根目录，确保只保留一个 ACMahjong JAR。保留原有 messages.yml、tables.txt 和玩法配置。如果原来使用 Key 版，请先从 config.yml 删除顶层 key 那一行，勿分享含密钥的备份。
4. 启动后在控制台执行 ce workflow default 生成资源包，配置资源包分发。空闲服执行 acmahjong test 自检。客户端接受资源包后用 /acmahjong help 查看指令。

## 从源码构建

使用 JDK 21、Maven 3.9 和 PowerShell。先准备启动过的上述基线服务器，依赖版本与校验值见 install-vv.ps1。脚本仅从指定目录读取依赖并安装到本地 Maven 仓库。

    ./install-vv.ps1 -Server 'D:\PaperTest'
    mvn clean verify

将 acmahjong-paper/target 中非 original- 开头的插件 JAR 放入 plugins，并将 craftengine/acmahjong 复制到 plugins/CraftEngine/resources/ 下。源码包不附带第三方服务器或插件。
