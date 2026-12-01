package com.pcbstudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.pcbstudio.presentation.theme.PcbStudioTheme
import com.pcbstudio.presentation.ui.project.ProjectListScreen
import com.pcbstudio.presentation.ui.project.EditorScreen
import dagger.hilt.android.AndroidEntryPoint

/** The single activity hosting all Compose screens. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PcbStudioTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = "projects") {
                    composable("projects") { ProjectListScreen(onOpen = { nav.navigate("editor/$it") }) }
                    composable("editor/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                        EditorScreen(onBack = { nav.popBackStack() })
                    }
                }
            }
        }
    }
}
