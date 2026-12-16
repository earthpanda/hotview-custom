# 热榜视界定制版

热榜视界是面向 Android TV 的热点浏览应用，按电视遥控器操作设计首页卡片、榜单详情和阅读跳转。项目用于学习研究 TrendRadar 这类公开信息聚合项目在电视端的产品结构与交互实现。

## 项目定位

本项目研究公开热点数据在电视大屏上的分组、排序、刷新、焦点保持和详情浏览。应用会逐步接入经过核对的公开数据源，并在电视端提供清晰的栏目入口和可返回的阅读路径。

## 工程结构

- `app` 负责电视应用、首页卡片、榜单和详情页面。
- `app-updater` 负责应用自身 Release 的更新检查和安装校验。
- `design` 保存本项目的通用界面资源和预览材料。
- `sdk-maven` 保存构建所需的本地播放器依赖。

## 研究依据

研究基线来自 [TrendRadar](https://github.com/sansan0/TrendRadar)，本地研究副本位于 `D:\work\as\hotview-research`。研究副本只用于本机分析，不随本仓库发布。

## 构建

项目使用 JDK 17 和 Android SDK 36。Release 构建关闭代码压缩，签名配置从本机 `keystore.properties` 读取。签名文件不随仓库提交。

```powershell
.\gradlew.bat --no-daemon :app:assembleDebug
```

这是一个学习研究项目。使用公开数据和第三方服务时，请遵守服务条款、版权要求和适用法律法规。
