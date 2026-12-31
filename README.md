# AirGesture Douyin Lite · 隔空翻页

用安卓手机的前置相机识别捏合手势，在抖音正式版里切换视频。识别在本机完成，无需 Root、云端服务或额外硬件。

**[下载 Android 试用版 APK](https://github.com/32asd/AirGesture-Douyin/releases/latest)** · [SHA-256 校验值](apks/SHA256SUMS) · [使用与测试说明](FORK.md) · [权限与隐私](PRIVACY.md)

## 快速上手

适用于 Android 8.0 及以上的 ARM64 手机。包名为 com.airgesture.douyin。试用包采用本地开发测试签名，已关闭调试，尚未进行真机验收。

1. 安装后授权相机，按提示启用本应用的无障碍服务。若安装了原版，请先关闭原版的相机识别。
2. 点“开启手势”，先在预览页练习。张开手掌正对镜头，让五指都在画面中。
3. 切到抖音，等顶部提示“已就绪”，再捏一下拇指和食指。

| 操作 | 起始姿势 | 动作 |
|---|---|---|
| 下一条 | 张开手掌正对镜头 | 拇指食指捏一下，0.7 秒内松开 |
| 上一条 | 张开手掌正对镜头 | 拇指食指捏住约 0.7 秒，再松开 |

## 适用范围

应用检查活动窗口的包名和边界，只向抖音正式版发送纵向滑动。它无法区分视频流、评论或私信。进入其他页面前请从通知栏关闭手势。APK 没有联网权限。安装前请核对 SHA-256，并了解无障碍服务的权限范围。

## 源码

- [识别算法](app/src/main/java/com/airgesture/detector/)和[相机管理](app/src/main/java/com/airgesture/camera/)
- [手势与图像转换测试](tools/Check.kt)和[复测步骤](FORK.md)
- [原作者的历史说明](UPSTREAM.md)

本项目是 [7wiligh7/Air-gesture v1.1.8](https://github.com/7wiligh7/Air-gesture/tree/v1.1.8) 的独立修改版，专注单手纵向翻页。与抖音官方无关联。上游代码版权归 7wiligh7，沿用 [MIT 许可证](LICENSE)。第三方组件见 [NOTICE](NOTICE)。
