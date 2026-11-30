# 守卫模组 · Guard Mod

Minecraft **1.21.1** / **NeoForge 21.1.x** 的守卫模组。召唤一只属于你的铁傀儡守卫，用聊天栏指令让它干活。

## 它能做什么

- **砍树**：自动找出周围 12 格内的原木并砍掉（最多 48 段），掉落物留在地上
- **挖矿**：挖掉周围 14 格内的矿石，可以指定矿物名（钻石 / 铁 / 金 / 煤 / 铜 …），不写就是所有矿
- **寻找**：从你头顶一直逐层扫描到地底，报告某种矿物或植物的**精确坐标**（钻石矿、向日葵、树苗、小麦…）
- **建房子**：盖一间 7×7 的小木屋，带门洞、玻璃窗、火把和工作台
- **护卫玩家**：默认开启，自动攻击**玩家 10 格范围内**的敌对生物，会主动走过去打
- **跟随**：没任务时自动跟着你，距离太远会追上来

## 怎么拿到 jar（两种方式）

### A. 云端自动出 jar（不用装 Java，推荐）

工程里已经放好 `.github/workflows/build.yml`，由 GitHub 的服务器帮你编译，手机也能操作。

1. 解压本 zip，在 GitHub 新建一个仓库（公开 / 私有都行）。
2. 网页点 `Add file → Upload files`，把解压出来的**全部文件**拖进去提交（包含 `.github` 这个隐藏文件夹）。
   - 如果 `.github` 没传上去：点 `Add file → Create new file`，文件名填 `.github/workflows/build.yml`，把本文末尾「附录」那段全文粘进去。
3. 打开仓库的 **Actions** 页，等 `构建守卫模组 jar` 跑出绿色勾（约 3～8 分钟）。
4. 点进这次运行 → 页面底部 **Artifacts** → 下载 `guardmod-jar`，解压就是 `guardmod-1.0.0.jar`。

> 下载 artifact 需要登录 GitHub，保留期默认 90 天。

### B. 本机一键构建

1. Windows 双击 `构建.bat`，macOS / Linux 运行 `./build.sh`。首次会下载 Gradle 和依赖，耐心等几分钟。
2. 成功后在 `build/libs/` 里得到 `guardmod-1.0.0.jar`。
3. 把它复制到 `.minecraft/mods/`，用 NeoForge 21.1.x 启动 1.21.1 即可。单人、局域网、服务器都能用（服务端装就行）。

> 环境要求：能运行 Gradle 的 **JDK 17+**（推荐直接装 JDK 21）。编译用的 Java 21 工具链由 `settings.gradle` 里的 foojay 插件自动补；Gradle 本身不用单独安装，工程自带 wrapper。

## 指令

根命令是 `/guard`，也可以直接打中文 `/守卫`。下面两种写法都行。

| 指令 | 作用 |
| --- | --- |
| `/guard 召唤` | 召唤一只守卫（每人一只） |
| `/guard 砍树` | 砍附近的树 |
| `/guard 挖矿` | 挖附近所有矿石 |
| `/guard 挖矿 钻石` | 只挖钻石矿（含深层钻石矿） |
| `/guard 寻找 钻石` | 找钻石矿并报坐标 |
| `/guard 寻找 向日葵` | 找向日葵并报坐标 |
| `/guard 建房子` | 在身边盖小木屋 |
| `/guard 护卫` | 开 / 关护卫模式 |
| `/guard 跟随` | 让守卫跟着你 |
| `/guard 停止` | 停止当前任务 |
| `/guard 解散` | 移除守卫 |
| `/guard 状态` | 查看当前任务、护卫开关、血量 |
| `/guard 帮助` | 查看全部可查找目标 |

英文对照：`summon / chop / mine / find / build / protect / follow / stop / dismiss / status / help`（`mine` 和 `find` 后面跟英文参数，如 `mine diamond`、`find sunflower`）。

**能找的东西**：钻石、铁、金、煤、铜、绿宝石、青金石、红石、石英、下界合金、矿（全部矿石）、树 / 原木、蒲公英、虞美人、向日葵、花、树苗、小麦、仙人掌、南瓜、甘蔗。

## 几点说明

- 守卫是**原版铁傀儡**改的，100 血、不会被击退；它身上的名字是「XXX 的守卫」。
- 砍树 / 挖矿 / 寻找都只在**已加载的区块**里工作；想找深层钻石，站到矿洞里再下指令会更准。
- 盖房子会先清出 7×7×5 的空间，别在箱子旁边下这个指令。
- 护卫判定是以**玩家**为中心 10 格（上下 8 格），苦力怕、末影人这类 `Enemy` 生物也会被打。
- 守卫状态存在服务器内存里：**重启游戏 / 换存档后要重新 `/guard 召唤`**，原来的铁傀儡会变回普通铁傀儡。
- 想调数值（范围、上限、伤害）直接改 `GuardMod.java` 里的常量，重新构建一次即可。

## 构建失败怎么办

常见原因与处理：

1. 报 `Could not resolve net.neoforged:neoforge` → 网络访问不到 NeoForge 仓库，挂代理或换网络再试（走云端方案 A 不会有这个问题）。
2. 报 `Cannot find a Java 21 toolchain` → 装一个 JDK 21，或在 IDE 里把 Gradle JVM 设为 JDK 21。
3. 报某个方法 / 类找不到 → 把完整报错发给我，我按你实际的 NeoForge 小版本修正。

国内下载 Gradle 慢时，可以把 `gradle/wrapper/gradle-wrapper.properties` 里的
`distributionUrl` 换成
`https://mirrors.cloud.tencent.com/gradle/gradle-9.2.1-bin.zip`。

## 附录：云端构建配置全文

仅当 `.github` 文件夹没上传成功时，才需要手动新建 `.github/workflows/build.yml` 并粘贴以下内容：

```yaml
name: 构建守卫模组 jar

on:
  push:
    branches: [ main, master ]
  workflow_dispatch:

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - name: 拉取源码
        uses: actions/checkout@v4

      - name: 安装 JDK 21
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '21'

      - name: 赋予 gradlew 执行权限
        run: chmod +x ./gradlew

      - name: 构建
        run: ./gradlew build --no-daemon

      - name: 上传 jar（在 Actions 页面下载）
        uses: actions/upload-artifact@v4
        with:
          name: guardmod-jar
          path: build/libs/*.jar
          if-no-files-found: error
```
