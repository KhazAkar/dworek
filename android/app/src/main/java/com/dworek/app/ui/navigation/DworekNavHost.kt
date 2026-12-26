package com.dworek.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dworek.app.di.AuthStore
import com.dworek.app.ui.screens.AddFoodScreen
import com.dworek.app.ui.screens.HomeScreen
import com.dworek.app.ui.screens.PlanScreen
import com.dworek.app.ui.screens.SetupScreen
import com.dworek.app.ui.screens.TodayScreen
import com.dworek.app.ui.screens.WorkoutScreen
import org.koin.compose.koinInject

sealed class Screen(val route: String, val label: String, val icon: ImageVector) {
    object Today : Screen("today", "Today", Icons.Filled.Star)
    object Plan : Screen("plan", "Plan", Icons.Filled.DateRange)
    object Workout : Screen("workout", "Workout", Icons.Filled.ShoppingCart)
    object Home : Screen("home", "Home", Icons.Filled.Home)
    object Setup : Screen("setup", "Setup", Icons.Filled.Person)
}

val bottomNavItems = listOf(Screen.Today, Screen.Plan, Screen.Workout, Screen.Home, Screen.Setup)

@Composable
fun DworekNavHost() {
    val navController = rememberNavController()
    val authStore: AuthStore = koinInject()
    val startDestination = if (authStore.isAuthenticated) "today" else "setup"

    Scaffold(
        bottomBar = {
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentDestination = navBackStackEntry?.destination

            NavigationBar {
                bottomNavItems.forEach { screen ->
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = screen.label) },
                        label = { Text(screen.label) },
                        selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true,
                        onClick = {
                            navController.navigate(screen.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("today") {
                TodayScreen(
                    onNavigateToAddFood = { navController.navigate("add_food") },
                    onNavigateToEditFood = { entityId ->
                        navController.navigate("add_food?entityId=$entityId")
                    }
                )
            }
            composable(
                route = "add_food?entityId={entityId}",
                arguments = listOf(
                    navArgument("entityId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val entityId = backStackEntry.arguments?.getString("entityId")
                AddFoodScreen(
                    entityId = entityId,
                    onNavigateBack = { navController.popBackStack() }
                )
            }
            composable("plan") { PlanScreen() }
            composable("workout") { WorkoutScreen() }
            composable("home") { HomeScreen() }
            composable("setup") { SetupScreen(onConnected = {
                navController.navigate("today") {
                    popUpTo("setup") { inclusive = true }
                }
            }) }
        }
    }
}
