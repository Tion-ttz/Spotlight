# 让 Spotlight 找到应用里的内容

应用可以分别提供下面的入口。对外共享哪些数据、哪些操作可以执行，由内容所属的应用决定。

| 想要的体验 | 使用的 Android 接口 | 适用系统 |
| --- | --- | --- |
| 在 Spotlight 里直接看到文章、笔记等搜索结果 | 平台 AppSearch，指定接收方包名和签名证书 | Android 12 及以上 |
| 用户选中你的应用后，打开你的搜索页 | `Intent.ACTION_SEARCH` 与 `SearchManager.QUERY` | Android 8.0 及以上 |
| 用户挑一条文字、链接或单张图片交给 Spotlight | Android Sharesheet 与 `Intent.ACTION_SEND` | Android 8.0 及以上 |

## 直接显示共享的搜索结果

发布方应使用平台的 `AppSearchManager` 或 Jetpack AppSearch 的 `PlatformStorage`。只存入应用自己的 `LocalStorage`，其他进程无法通过平台索引获取这些数据。

以一个只含可共享游记的独立数据库为例。下面的代码需要 API 31，将参数 `certificateSha256` 设为你信任的 Spotlight 构建的**签名证书** SHA-256 摘要，共 32 个原始字节。它与整个 APK 的 SHA-256 是两个不同的值。发布版和调试版可能使用不同证书。

```kotlin
import android.app.appsearch.AppSearchSchema
import android.app.appsearch.GenericDocument
import android.app.appsearch.PackageIdentifier
import android.app.appsearch.SetSchemaRequest

fun journalSchema(certificateSha256: ByteArray): SetSchemaRequest {
    require(certificateSha256.size == 32)
    fun text(name: String) = AppSearchSchema.StringPropertyConfig.Builder(name)
        .setIndexingType(AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES)
        .setTokenizerType(AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN)
        .build()

    val article = AppSearchSchema.Builder("SharedArticle")
        .addProperty(text("title"))
        .addProperty(text("description"))
        .addProperty(AppSearchSchema.StringPropertyConfig.Builder("url").build())
        .build()

    val reader = PackageIdentifier("com.spotlight.app", certificateSha256)
    return SetSchemaRequest.Builder()
        .addSchemas(article)
        .setSchemaTypeVisibilityForPackage("SharedArticle", true, reader)
        .build()
}

private class ArticleBuilder(id: String) :
    GenericDocument.Builder<ArticleBuilder>("trips", id, "SharedArticle")

fun sampleArticle(): GenericDocument = ArticleBuilder("sunrise")
    .setPropertyString("title", "黄山日出")
    .setPropertyString("description", "周六早上一起看云海，记得带上相机和外套。")
    .setPropertyString("url", "https://example.org/travel")
    .build()
```

1. 为可共享的内容创建一个 `AppSearchSession`。已有数据库更新 schema 时，应一并保留其它类型、版本和可见性配置。
2. 用 `session.setSchema` 提交上面的配置。确认成功后，通过 `PutDocumentsRequest.Builder().addGenericDocuments(sampleArticle()).build()` 和 `session.put` 写入数据，检查返回结果，完成后关闭会话。
3. 在 Spotlight 选「应用内」，输入 `黄山`。在「全部」中显示结果还需要开启「在『全部』中显示个人内容」。
4. 发布方应同步内容的修改和删除。撤回共享时更新 schema 可见性。用户主动另存的文字收藏独立于源文档。

授权以 **schema 类型** 为单位。请分开存放公开摘要和私人内容，并使用事先核对的证书指纹。可以用 `apksigner verify --print-certs Spotlight.apk` 在可信副本上查看证书。重新签名或更换安装渠道后需要重新核对。

Spotlight 按相关度读取一页结果，页面大小为 12，默认展示文档摘要。识别的字符串字段按以下顺序取首个非空值。

| 用途 | 字段 |
| --- | --- |
| 标题 | `name`、`title`、`subject` |
| 摘要 | `description`、`text`、`body`、`snippet`、`summary` |
| 跳转地址 | `url`、`webUrl`，需为带主机名且不含用户信息的 HTTP(S) 网址 |

推荐为详情页提供 HTTPS App Link。用户点按域名后由 Android 决定打开方式。Spotlight 不执行文档中任意的 Intent 或自定义协议。没有标题时会尝试从摘要或链接生成标题，缺少可展示字段的结果会被忽略。

参考 [AppSearch 概览](https://developer.android.com/develop/ui/views/search/appsearch)、[SetSchemaRequest.Builder](https://developer.android.com/reference/android/app/appsearch/SetSchemaRequest.Builder) 和 [GlobalSearchSession](https://developer.android.com/reference/android/app/appsearch/GlobalSearchSession)。

## 打开应用内搜索页

在你的应用中公开一个可以安全接收搜索请求的 Activity。Spotlight 只会列出当前可见、启用、允许外部启动且没有额外组件权限要求的搜索页，每个应用最多展示一个入口。

```xml
<activity android:name=".SearchActivity" android:exported="true">
    <intent-filter>
        <action android:name="android.intent.action.SEARCH" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
</activity>
```

在 `onCreate` 中处理启动 Intent。若复用 Activity，还要在 `onNewIntent` 中处理新查询。

```kotlin
fun searchQuery(intent: android.content.Intent): String? {
    if (intent.action != android.content.Intent.ACTION_SEARCH) return null
    return intent.getStringExtra(android.app.SearchManager.QUERY)
        ?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
}
```

搜索词由外部提供。应用应按普通文本处理，在自己的搜索界面显示结果。打开搜索页不会向 Spotlight 返回私有数据库的内容。

## 分享一条内容

使用系统分享菜单即可，无需与 Spotlight 耦合。文字或链接使用 `text/plain` 和 `EXTRA_TEXT`，可通过 `EXTRA_SUBJECT` 附带标题。单张图片使用 `image/*` 的具体 MIME 类型、可读的 `content://` URI 和临时读取授权。

```kotlin
fun shareImage(activity: android.app.Activity, uri: android.net.Uri) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = activity.contentResolver.getType(uri) ?: "image/*"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        clipData = android.content.ClipData.newRawUri("image", uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    activity.startActivity(android.content.Intent.createChooser(send, null))
}
```

图片分享仅用于按需提取文字。用户先点按「在本机识别」，再确认是否保存可编辑的文字。需要让原图也能被搜索时，在 Spotlight 的「照片」里通过系统选择器添加图片或文件夹。
