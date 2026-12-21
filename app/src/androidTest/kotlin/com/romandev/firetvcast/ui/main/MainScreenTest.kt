package com.romandev.firetvcast.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** UI tests for [com.romandev.firetvcast.ui.main.MainScreen]. */
class MainScreenTest {

  @get:Rule val composeTestRule = createAndroidComposeRule<ComponentActivity>()

  @Before
  fun setup() {
    composeTestRule.setContent { MainScreen(tvHost = null) }
  }

  @Test
  fun noTvSelected_showsPlaceholderAndDisablesTest() {
    composeTestRule.onNodeWithText("Ninguna tele seleccionada todavía").assertExists()
    composeTestRule.onNodeWithText("Selecciona una tele primero").assertExists()
  }

  @Test
  fun searchButton_exists() {
    composeTestRule.onNodeWithText("Buscar tele en la red").assertExists()
  }
}
