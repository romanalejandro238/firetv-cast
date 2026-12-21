package com.romandev.firetvcast

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Main : NavKey

@Serializable data class Send(val url: String = "") : NavKey

@Serializable data object History : NavKey
