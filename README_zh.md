<div align="center">

# Motion Photo Manager（动态照片管理器）

**一款专注于本地批量管理动态照片的 Android 工具，也是对 Jetpack Compose 物理动效、可打断手势与相册级交互细节的深度探索。**

[English](./README.md) | **简体中文**

[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Privacy](https://img.shields.io/badge/数据处理-100%25%20本地离线-0F9D58)](#隐私说明)

</div>

---

## 项目初衷

动态照片（Motion Photo）在 JPEG 图片尾部内嵌了一整段 MP4 视频，日积月累会占用大量存储空间。拆分或清理动态照片在原理上并不复杂，因此这个项目更多承载了我在 **UI 与交互工程细节上的深入打磨**——包括可随时打断与接管的共享元素过渡、连续变形的浮动控制台、跟手不冲突的多层手势以及克制细腻的触觉反馈。

---

## UI 与交互细节探索

### 可打断、可接管的共享元素过渡
- **中途拦截与半空接住**：在照片放大打开的过程中直接下拉，可以立刻打断弹簧动画并接管拖拽返回；在照片缩小飞回网格的过程中再次点击同一张缩略图，可以直接在半空“接住”它并重新平滑放大。
- **顶栏与日期条层级分切**：被顶部标题栏或吸顶日期条遮挡一部分的照片，起飞时先在顶栏下层展开，顶部离开遮挡线后再切换至上层；返回时同样先在上层缩小，进入遮挡区后按蒙层透明度平滑分切并切回下层，避免层级突跳。
- **绝对保持网格滚动位置**：无论浏览后从哪张照片返回（即使在预览页左右滑到了屏幕外的照片），列表都不会自动滚动破坏原有浏览位置；目标不在当前屏幕时，缩小动画会优雅地向屏幕中央收缩淡出。
- **近端勾选叠加色渐变**：已选照片打开或关闭预览时，勾选遮罩与右上角复选框随图片本体同步缩放，并仅在贴近网格缩略图的 35% 区间内平滑淡出/淡入，避免放大过程出现大面积色块闪烁。

### 变形浮动控制台与「拔萝卜式」详情面板
- **胶囊浮条到透明胶卷的变形**：未选照片时控制台呈胶囊状悬浮；选中照片后展开显示已选缩略图与空间统计；进入预览页时：
  - 若无已选照片，胶囊保持完整形态整块向下滑出屏幕；
  - 若有已选照片，底部操作行下移收起，上半部分平滑落底并铺满屏幕宽度，化作无背景色的透明胶卷条，同时「已选择」角标（勾 + 数量）从缩略图列表背后水平伸出并同排对齐。
- **一体化上拉详情面板**：在照片本体或底部胶卷条上直接上滑（全过程根坐标系跟手），胶卷条保持在顶部不动，下方拉出圆角深色详情底板；上方预览照片自动等比缩放到顶栏与详情面板之间的剩余空间内，且依然支持左右翻页。
- **两段式下滑退出**：详情展开时，在照片或面板上下滑、单击画面或按返回键先收起详情；收起后再次下滑才触发返回照片网格。
- **按需加载本地元数据**：展示总大小、静态照片与内嵌视频大小、实况时长（`MediaMetadataRetriever`）、拍摄设备与曝光参数（`ExifInterface`）、存储路径，以及基于系统 `Geocoder` 的反向地理编码拍摄地点（无编码器或离线时自动降级显示经纬度，点击可弹窗确认唤起地图应用）。

### 相册级实况预览体验
- **零黑帧切换与 3 页滑动窗口预加载**：进入或切换预览页时立即在后台预提取当前与前后各 1 张照片的实况视频和 Coil 缓存，滑出窗口自动释放 `MediaPlayer`；播放前保持静态图垫底，待 `MediaPlayer` 确认首帧渲染完成（`MEDIA_INFO_VIDEO_RENDERING_START`）后再无闪烁切换至视频层。
- **跟手缩放与长按播放**：双击或双指捏合均以触控中心为锚点流畅缩放；长按画面触发微震并循环播放实况视频，静音状态在同一次预览会话内跨照片保持记忆，且精确区分长按松手与后续点击/翻页，不会误触关闭详情或缩放。
- **沉浸模式与顶部全库列表**：单击画面一键切换无遮挡沉浸模式，同时首页顶栏通过 `ignoringVisibility` 锁定状态栏占位，从沉浸模式直接返回时首页布局零抖动；点击左上角文件名/页码区域可向下展开全部照片缩略图条，自动居中定位并支持点击直达。

### 顺手的网格浏览、排序与触觉反馈
- **5 种排序模式与统一矢量图标**：支持按拍摄时间（最新/最旧优先）以及按视频体积、静态照片体积、文件总体积（从大到小）排序；顶栏与菜单图标均采用与帮助按钮一致的 `2.dp` 线宽和统一圆角方形轮廓绘制（视频采用方形胶片样式），搭配高比例正/倒三角角标。
- **滑动多选与边缘自动滚动**：长按缩略图后直接滑动即可批量选中或取消，滑至列表顶部或底部边缘自动匀速滚动，每扫过一张新照片伴随轻量 `CLOCK_TICK` 震动反馈。
- **隐藏式快速滚动条**：列表滚动时右侧自动浮现细滑块，停顿 1.2 秒自动隐去；按住拖动滑块可在左侧悬浮气泡实时显示当前月份或对应体积。
- **长按清空已选**：长按底部浮条左侧「已选择 X 项」弹出二次确认对话框，一键清空当前全部已选。

---

## 核心功能

- **三种导出模式**：
  - **保留照片**：移除内嵌视频及厂商尾部数据，无损导出静态 JPEG / HEIC 图片（完整保留 Ultra HDR GainMap）。
  - **保留视频**：无损提取纯净的内嵌 MP4 / MOV 视频为独立视频文件（自动剔除三星 SEF、OPPO `jxrs`/副视频、华为/荣耀 `LIVE_` 等尾部数据）。
  - **照片 + 视频**：分别导出纯净静态图片与视频文件。
- **原文件安全策略**：可自由选择保留原始动态照片，或在导出成功后将原文件移入系统回收站（遵循系统删除确认机制）。
- **实时空间统计**：选中照片与批量处理过程中实时展示原文件体积、转换后体积与预计释放空间。
- **双语界面**：完整支持简体中文与英文。

---

## 使用方法

1. 首次启动授予媒体访问权限（图片、位置权限，以及可选的视频权限用于配对 vivo / Apple 双文件实况照片）。
2. 在照片网格中点击照片进入预览；点击复选框、日期标题或长按滑动进行批量选择。
3. 在首页顶部选择「保留照片」「保留视频」或「照片 + 视频」，并按需勾选「删除原图」。
4. 点击底部控制台主按钮并确认，即可开始本地批量处理。
5. 导出文件优先保存至原文件所在目录；若无法获取原目录，则保存至 `DCIM/Camera`。

---

## 导出文件命名

| 导出类型 | 文件名示例 |
| --- | --- |
| 静态图片 | `STILL_IMG_20260101_120000.jpg` |
| 内嵌视频 | `VIDEO_IMG_20260101_120000.mp4` |

---

## 兼容性

- **系统要求**：Android 10（API 29）及以上
- **支持架构**：`arm64-v8a`
- **动态照片识别**：无需依赖固定文件名前缀，支持全量扫描 JPEG / HEIC / HEIF（配合本地元数据缓存加速二次加载）及可选双文件实况配对：
  - **Google Pixel / Android 标准**：Motion Photo 1.0（JPEG / HEIC `mpvd`）与旧版 MicroVideo（完整保留 Ultra HDR GainMap）
  - **Samsung Galaxy**：One UI SEF JPEG（`MotionPhoto_Data`、`mpv2`/`mpv3`、双流 `MotionPhoto_AutoPlay`）及 HEIC（`mpvd` / `sefd`，保留 Ultra HDR GainMap）
  - **Xiaomi / Redmi**：MIUI / HyperOS `MicroVideo` 与 `MotionPhoto`（自动抹除 `0x8897` 私有动态标志并保留 Ultra HDR GainMap）
  - **OPPO / OnePlus / Realme**：ColorOS 15/16 `OpCamera` / `OLivePhoto`（精准剔除 `jxrs` 尾与双流 `live.subVideo`，保留 Ultra HDR GainMap）
  - **vivo / iQOO**：OriginOS 单文件动态照片及双文件 `.jpg + .mp4` 配对（自动剥离 `vivo` 私有尾部）
  - **Huawei / Honor**：华为 40 字节与荣耀 60 字节版本化 `LIVE_` 尾部格式（EMUI / HarmonyOS / MagicOS）
  - **Meizu**：旧版 `LivePhoto` XMP 格式
  - **Apple iOS**：拷贝至安卓的 `.HEIC`/`.JPG` + `.MOV` Live Photo 双文件配对（通过 `ContentIdentifier` UUID 关联并保留 Apple `HDRGainMap`）

> [!NOTE]
> 不同手机厂商的动态照片封装格式与命名规则存在差异，建议首次使用时先用少量照片测试导出结果，确认无误后再开启「删除原图」进行大批量清理。

---

## 技术栈

- **语言与界面**：Kotlin、Jetpack Compose、Material 3、[Capsule](https://github.com/Kyant0/Capsule) 连续圆角（Squircle）
- **媒体与系统能力**：Android `MediaStore`、`ExifInterface`、`MediaMetadataRetriever`、`MediaPlayer`、`Geocoder`
- **图片加载**：[Coil](https://coil-kt.github.io/coil/)

---

## 从源码构建

1. 克隆仓库：
   ```bash
   git clone https://github.com/lsy223622/MotionPhotoManager.git
   ```
2. 使用 Android Studio 打开项目并等待 Gradle 同步完成。
3. 连接 `arm64-v8a` 架构的 Android 10+ 设备，运行 `app` 模块即可。

---

## 隐私说明

所有照片扫描、预览播放、EXIF 解析与音视频拆分均在设备**本地离线完成**。应用未声明 `INTERNET` 网络权限，不会将任何照片或元数据上传至服务器。

---

## 问题反馈

如遇到未识别的动态照片格式或特定机型兼容问题，欢迎提交 [Issue](https://github.com/lsy223622/MotionPhotoManager/issues)，并附上设备型号、Android 版本及复现步骤（请勿上传包含个人隐私的原始照片）。
