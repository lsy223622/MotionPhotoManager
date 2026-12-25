<div align="center">

# Motion Photo Manager（动态照片管理器）

**一款专注于本地批量管理、提取与无损跨格式转换动态照片 / 实况照片的 Android 工具，也是对 Jetpack Compose 物理动效、实时毛玻璃与全链路可打断手势的深度探索。**

[English](./README.md) | **简体中文**

[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.x-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Privacy](https://img.shields.io/badge/数据处理-100%25%20本地离线-0F9D58)](#隐私说明)

</div>

---

## 项目初衷

各大手机厂商的动态照片 / 实况照片封装格式互不相同——有的在 JPEG 尾部拼接 MP4，有的将视频封装进 HEIC 的 `mpvd`/`sefd` Box，还有的采用静图 + 伴生视频双文件配对。**Motion Photo Manager** 致力于以 **100% 本地离线、零重编码** 的方式统一管理所有主流厂商的动态照片（支持无损提取与跨格式无损互转，完整保留 EXIF 与 Ultra HDR GainMap），同时在 **Jetpack Compose 交互与视觉工艺** 上做到极致：全链路可打断弹簧动效、实时 GPU 毛玻璃、连续曲率圆角与克制细腻的触觉反馈。

---

## UI 与交互细节探索

### 实时 GPU 毛玻璃与统一通透视觉
- **顶栏与吸附日期条一体化毛玻璃**：在 Android 12+（API 31+）上采用基于 `GraphicsLayer` + `RenderEffect` 的实时背景模糊；首页顶栏与吸顶日期条共用同一块无接缝毛玻璃层，透明度由下至上平滑过渡至顶部完全不透明，且即将吸附的新日期条会在顶推交接过程中渐进呈现毛玻璃质感，零突变。
- **无边缘线查看页顶底栏**：查看页顶栏（直下边缘）与底栏/详情卡片（上边缘连续曲率 `20.dp` 大圆角）均采用无边框纯黑压暗毛玻璃，在纯黑留白区自然隐形融合，有高亮画面经过时文字依旧清晰易读。
- **统一的半透明控件语言**：首页顶栏模式按钮、选项大胶囊、未选中复选框及底部悬浮条均采用一致的半透明底色，选中态小胶囊与已选复选框保持不透明 `primary` 突出层级。

### 全链路可打断动效
- **可打断、可接管的共享元素过渡**：打开途中直接下拉可立刻拦截弹簧并接管返回；下拉不足阈值松手回弹途中也可随时再次接住；返回缩略图飞行途中再次点击可在半空重新接住放大。
- **可打断连续曲率下拉菜单**：右上角 3 个下拉菜单（提取/转换、排序方式、帮助说明）统一使用 `ContinuousRoundedRectangle(22.dp)` 与单一 `Animatable` 弹簧驱动，打开/收回中途再次点击可从当前帧无缝折返，绝不瞬跳。
- **顶栏与日期条层级分切**：被顶栏或吸顶日期条遮挡一部分的照片起飞与返回时按蒙层平滑分切，且绝对保持原有网格滚动位置。

### 变形浮动控制台与「拔萝卜式」详情面板
- **胶囊浮条到毛玻璃胶卷的变形**：未选照片时呈 `40.dp` 连续曲率毛玻璃胶囊悬浮；选中后展开显示已选缩略图与体积统计；进入预览页后平滑铺满屏幕底部化作毛玻璃胶卷条。
- **一体化上拉详情面板**：在照片或底栏上滑拉出详情卡片，上方照片自动等比缩放到剩余视口内，并支持两段式下滑退出。
- **丰富的本地元数据**：新增**封装格式**展示（含 `· Ultra HDR` 标记），并展示总大小、静态照片与实况视频体积、实况时长（`MediaMetadataRetriever`）、拍摄设备与曝光参数（`ExifInterface`）、存储路径与反向地理编码拍摄地点（`Geocoder`，点击可唤起地图）。

### 相册级实况预览与顺手网格交互
- **零黑帧切换与 3 页滑动窗口预加载**：后台预提取当前及相邻照片的视频与 Coil 缓存，待首帧渲染完成后无闪烁切换至视频层。
- **跟手缩放与长按播放**：双击与双指捏合以触控中心为锚点流畅缩放；长按画面触发微震并循环播放实况视频，静音状态跨翻页记忆。
- **5 种排序与防误触滑块**：支持按拍摄时间、视频体积、照片体积、总体积排序；长按缩略图滑动可批量多选；右侧快速滚动条仅在滑块可见时于滑块自身响应拖动，彻底避免点击最右列复选框时误触跳转。

---

## 核心功能

通过首页右上角下拉菜单在 **提取** 与 **转换** 两种工作模式间自由切换：

### 提取模式
- **照片**：移除内嵌视频及厂商尾部数据，无损导出静态 JPEG / HEIC 图片（完整保留 Ultra HDR GainMap 与 EXIF）。
- **视频**：无损提取纯净的内嵌 MP4 / MOV 视频为独立视频文件（自动剔除三星 SEF、OPPO `jxrs`/副视频、vivo 私有尾、华为/荣耀 `LIVE_` 等尾部数据）。
- **照片 + 视频**：分别导出纯净静态图片与视频文件。

### 无损转换模式（零像素 / 零视频重编码）
- **转为 Android 标准（Google Motion Photo 1.0）**：将各厂商单/双文件动态照片无损封装为标准 Google Motion Photo 1.0（JPEG 保持 JPEG 并重算 `APP2 MPF` GainMap 偏移；HEIC 保持 HEIC 并平移 `iloc` 偏移、主 XMP 置顶 `iinf` 并追加 `mpvd`）。
- **转为 Apple 实况（Apple Live Photo）**：无损导出配对静图（向 JPEG/HEIC EXIF 注入 Apple MakerNote Tag 17 `0x0011` UUID，完整保留原 EXIF 与 Ultra HDR GainMap）与符合 iOS 规范的 QuickTime `.mov`（`ftyp("qt  ")`、`stco`/`co64` 重算、`hev1→hvc1`、QuickTime `mp4a` v1 `wave`、`mebx` `still-image-time` 轨道及 `com.apple.quicktime.content.identifier`）。
- **智能跳过保护**：已是目标格式的照片会自动跳过——不会重复导出，且即使勾选「删除原图」也绝不会被移入回收站，批量完成后通过 Toast 汇总转换/跳过/失败数量。

### 原文件安全策略与实时统计
- 可自由选择保留原始文件，或在成功处理后将原文件移入系统回收站（遵循系统确认机制）。
- 选中与处理过程中实时展示原文件体积、输出体积与预计释放空间；完整支持简体中文与英文界面。

---

## 使用方法

1. 首次启动授予媒体访问权限（图片、位置权限，以及可选的视频权限用于配对 vivo / Apple 双文件实况照片）。
2. 在照片网格中点击照片进入预览；点击复选框、日期标题或长按滑动进行批量选择。
3. 在首页顶部下拉选择 **提取**（照片 / 视频 / 照片+视频）或 **转换**（Android 标准 / Apple 实况），并按需勾选「删除原图」。
4. 点击底部控制台主按钮并确认，即可开始本地批量处理。
5. 输出文件优先保存至原文件所在目录；若无法获取原目录，则保存至 `DCIM/Camera`。

---

## 输出文件命名

| 工作模式 | 输出类型 | 文件名示例 |
| --- | --- | --- |
| 提取 | 静态图片 | `STILL_IMG_20260101_120000.jpg` |
| 提取 | 内嵌视频 | `VIDEO_IMG_20260101_120000.mp4` |
| 转换 → Android 标准 | Google Motion Photo 1.0 | `MP_IMG_20260101_120000.jpg` / `.heic` |
| 转换 → Apple 实况 | 配对静图 + QuickTime MOV | `LIVE_IMG_20260101_120000.jpg` + `LIVE_IMG_20260101_120000.mov` |

---

## 兼容性

- **系统要求**：Android 10（API 29）及以上（Android 12+ 启用实时 GPU 毛玻璃，Android 10–11 自动降级半透明底色）
- **支持架构**：`arm64-v8a`
- **动态照片识别**：无需依赖固定文件名前缀，支持 8 并发全量扫描 JPEG / HEIC / HEIF（配合本地扫描缓存加速二次加载）及可选双文件实况配对：
  - **Google Pixel / Android 标准**：Motion Photo 1.0（JPEG / HEIC `mpvd`）与旧版 MicroVideo（完整保留 Ultra HDR GainMap）
  - **Samsung Galaxy**：One UI SEF JPEG（`MotionPhoto_Data`、`mpv2`/`mpv3`、双流 `MotionPhoto_AutoPlay`）及 HEIC（`mpvd` / `sefd`，保留 Ultra HDR GainMap）
  - **Xiaomi / Redmi**：MIUI / HyperOS `MicroVideo` 与 `MotionPhoto`（自动抹除 `0x8897` 私有动态标志并保留 Ultra HDR GainMap）
  - **OPPO / OnePlus / Realme**：ColorOS 15/16 `OpCamera` / `OLivePhoto`（精准剔除 `jxrs` 尾与双流 `live.subVideo`，保留 Ultra HDR GainMap）
  - **vivo / iQOO**：OriginOS 单文件动态照片及双文件 `.jpg + .mp4` 配对（自动剥离 `vivo` 私有尾部）
  - **Huawei / Honor**：华为 40 字节与荣耀 60 字节版本化 `LIVE_` 尾部格式（EMUI / HarmonyOS / MagicOS）
  - **Meizu**：旧版 `LivePhoto` XMP 格式
  - **Apple iOS**：拷贝至安卓的 `.HEIC`/`.JPG` + `.MOV` Live Photo 双文件配对（通过 `ContentIdentifier` UUID 关联并保留 Apple `HDRGainMap`）

> [!NOTE]
> 不同手机厂商的动态照片封装格式与命名规则存在差异，建议首次使用时先用少量照片测试结果，确认无误后再开启「删除原图」进行大批量处理。

---

## 技术栈

- **语言与界面**：Kotlin、Jetpack Compose、Material 3、[Capsule](https://github.com/Kyant0/Capsule) 连续圆角（Squircle）
- **图形与媒体能力**：Android `RenderEffect`（`GraphicsLayer`）、`MediaStore`、`ExifInterface`、`MediaMetadataRetriever`、`MediaPlayer`、`Geocoder`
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

所有照片扫描、预览播放、EXIF 解析、音视频提取与跨格式无损转换均在设备**本地离线完成**。应用未声明 `INTERNET` 网络权限，不会将任何照片或元数据上传至服务器。

---

## 问题反馈

如遇到未识别的动态照片格式或特定机型兼容问题，欢迎提交 [Issue](https://github.com/lsy223622/MotionPhotoManager/issues)，并附上设备型号、Android 版本及复现步骤（请勿上传包含个人隐私的原始照片）。
