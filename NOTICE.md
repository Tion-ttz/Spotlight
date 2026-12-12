# 第三方资源与服务

项目自身代码以 [MIT License](LICENSE) 发布。下列资源、SDK 与服务各自适用其许可或使用条款。

## 离线词典

[内置词典](app/src/main/assets/offline_dictionary.json) 由 [build_dict.py](build_dict.py) 合并 [项目词表](app/src/main/assets/dict_source.txt) 与 [ECDICT 核心词库](data/ecdict-core.json) 并清洗生成。[ECDICT](https://github.com/skywind3000/ECDICT) 使用 MIT 许可。

> Copyright (c) 2017 skywind3000
>
> Permission is hereby granted, free of charge, to any person obtaining a copy
> of this software and associated documentation files (the "Software"), to deal
> in the Software without restriction, including without limitation the rights
> to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
> copies of the Software, and to permit persons to whom the Software is
> furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
> FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
> LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
> OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
> SOFTWARE.

## 简繁搜索映射

[检索字表](app/src/main/resources/spotlight/han-variants.txt) 由 [生成脚本](scripts/build_han_variants.py) 基于 Unicode 15.1.0 的 [Unihan_Variants.txt](https://www.unicode.org/Public/15.1.0/ucd/Unihan.zip) 提取并修改，只保留基本多文种平面内单目标的 kSimplifiedVariant 映射，合并连续映射。© 2023 Unicode, Inc. [版权与许可声明](app/src/main/resources/spotlight/UNICODE-LICENSE.txt) 随代码及 APK 一起分发。

## 本机图片识别

应用集成 Google ML Kit [文字识别](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)（`text-recognition-chinese`）和[通用图片标签](https://developers.google.com/ml-kit/vision/image-labeling/android)（`image-labeling`）的随应用打包版本。图片在设备上推理，首次使用无需另行下载模型。

Google ML Kit 可能收集设备、性能、诊断和使用统计。详情参见 [ML Kit 使用条款](https://developers.google.com/ml-kit/terms) 和 [Android 数据披露说明](https://developers.google.com/ml-kit/android-data-disclosure)。从云盘选择的文件还受对应文件提供方的条款和隐私政策约束。

## Android 依赖

- [AndroidX](https://developer.android.com/jetpack/androidx)、[Jetpack Compose](https://developer.android.com/compose)、[Material Components](https://github.com/material-components/material-components-android)、[Kotlin](https://github.com/JetBrains/kotlin) 和 [Kotlin Coroutines](https://github.com/Kotlin/kotlinx.coroutines) 等依赖按各自项目许可分发。具体版本见 [app/build.gradle.kts](app/build.gradle.kts)。
- [XposedBridge API](https://api.xposed.info/) 的 `app/libs/xposed-api-82.jar` 仅以 `compileOnly` 方式参与编译，不会打包进 APK。相关开源组件使用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)。

## 在线服务

用户请求在线服务时，应用可能访问以下接口。是否提供结果、限流与数据使用规则由服务方决定。

- [有道词典](https://dict.youdao.com/) 提供在线释义。
- [Free Dictionary API](https://dictionaryapi.dev/) 提供英文释义。
- [MyMemory](https://mymemory.translated.net/) 提供机器翻译。

网页和站内搜索通过 Android 打开目标网址，搜索词会交给处理该链接的应用或浏览器及相应站点。站点名称用于标明搜索目的地，项目与所列服务没有隶属关系。
