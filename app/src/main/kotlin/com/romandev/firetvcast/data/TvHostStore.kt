package com.romandev.firetvcast.data

import android.content.Context

interface TvHostStore {
  fun get(): String?
  fun set(host: String)
  fun clear()
}

class DefaultTvHostStore(context: Context) : TvHostStore {

  private val prefs = context.getSharedPreferences("firetv_cast", Context.MODE_PRIVATE)

  override fun get(): String? = prefs.getString(KEY_TV_HOST, null)

  override fun set(host: String) {
    prefs.edit().putString(KEY_TV_HOST, host).apply()
  }

  override fun clear() {
    prefs.edit().remove(KEY_TV_HOST).apply()
  }

  private companion object {
    const val KEY_TV_HOST = "tv_host"
  }
}
