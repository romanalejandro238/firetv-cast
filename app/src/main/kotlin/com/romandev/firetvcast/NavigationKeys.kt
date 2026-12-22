package com.romandev.firetvcast

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Main : NavKey

@Serializable data class Send(val url: String = "") : NavKey

@Serializable data object History : NavKey

/** [openUrl] no nulo abre esa URL en una pestaña nueva al entrar (ej. al reabrir algo desde
 * [BrowserHistory]) — no es un identificador de pestaña, cada entrada a esta pantalla puede traer
 * la suya o ninguna. */
@Serializable data class Browser(val openUrl: String? = null) : NavKey

@Serializable data object BrowserHistory : NavKey
