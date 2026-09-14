package com.im.eimapp

import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient

/**
 * 文件选择辅助工具
 */
object WebChromeClientShim {

    /**
     * 依据页面的 <input accept="..."> 约束，构造文件选择 Intent。
     * 这里委托给系统实现，兼容性与体验最好。
     */
    fun createFileChooserIntent(params: WebChromeClient.FileChooserParams): Intent {
        return params.createIntent().apply {
            addCategory(Intent.CATEGORY_OPENABLE)
        }
    }

    /**
     * 从选择结果中提取 URI 数组
     */
    fun extractUris(data: Intent?): Array<Uri>? {
        if (data == null) return null
        val clipData = data.clipData
        return when {
            clipData != null -> Array(clipData.itemCount) { i -> clipData.getItemAt(i).uri }
            data.data != null -> arrayOf(data.data!!)
            else -> null
        }
    }
}
