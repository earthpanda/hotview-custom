# 今日热搜

今日热搜是面向 Android TV 的热点浏览应用。使用遥控器在左侧切换来源和新闻，右侧显示选中新闻的来源网页。

## 项目定位

本项目研究公开热点数据在电视大屏上的分组、排序、刷新、焦点保持和详情浏览。应用会逐步接入经过核对的公开数据源，并在电视端提供清晰的栏目入口和可返回的阅读路径。

GitHub Actions 每小时采集一次，按北京时间保留当天最新的 500 条。客户端通过 GitHub Pages 的 `client.json` 获取标题和链接，本地复用一小时内检查过的当天榜单。

## 工程结构

- `app` 负责电视应用、首页卡片、榜单和详情页面。
- `app-updater` 负责应用自身 Release 的更新检查和安装校验。

## 研究依据

研究基线来自 [TrendRadar](https://github.com/sansan0/TrendRadar)。

## 构建

项目使用 JDK 17 和 Android SDK 36。Release 构建关闭代码压缩，签名配置从本机 `keystore.properties` 读取。签名文件不随仓库提交。

```powershell
.\gradlew.bat --no-daemon :app:assembleDebug
```

这是一个学习研究项目。使用公开数据和第三方服务时，请遵守服务条款、版权要求和适用法律法规。
