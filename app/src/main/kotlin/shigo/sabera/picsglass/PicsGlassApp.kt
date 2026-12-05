/*
 * グラスへの接続手順（SDK の初期化・BleDeviceSelector・前回のグラスへの再接続）は
 * Sabera App SDK Samples（Copyright 2026 株式会社jig.jp, Apache License 2.0）の
 * KMP サンプルを元にしている。このアプリ向けに改変した（画面構成・権限の扱い・
 * デバッグ用の起動引数などを変更、追加）。
 */
package shigo.sabera.picsglass

import android.app.Application
import android.content.Context
import android.util.Log
import app.jigglass.glass.GlassesSDK
import app.jigglass.glass.SdkActivityHost
import app.jigglass.glass.SdkDevicePersistence

class PicsGlassApp : Application() {
    override fun onCreate() {
        super.onCreate()
        GlassesSDK.setLogger { tag, msg -> Log.d(tag, msg) }
        GlassesSDK.setProd(true)
        GlassesSDK.setDevicePersistence(PrefsDevicePersistence(this))
        SdkActivityHost.showBleDeviceSelectionDialog = null
    }
}

/** 前回つないだグラスを覚えておく。Sabera SDK サンプル（Apache-2.0）の実装を元にしている */
private class PrefsDevicePersistence(context: Context) : SdkDevicePersistence {
    private val prefs = context.applicationContext.getSharedPreferences("glass", Context.MODE_PRIVATE)

    override var lastDeviceId: String?
        get() = prefs.getString(KEY, null)
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY) else putString(KEY, value) }.apply()
        }

    private companion object {
        const val KEY = "last_device_id"
    }
}
