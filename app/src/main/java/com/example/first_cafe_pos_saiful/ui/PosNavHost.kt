package com.example.first_cafe_pos_saiful.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.first_cafe_pos_saiful.ui.board.BoardScreen
import com.example.first_cafe_pos_saiful.ui.debug.DebugScreen
import com.example.first_cafe_pos_saiful.ui.orders.OrdersScreen
import com.example.first_cafe_pos_saiful.ui.payment.PaymentScreen
import com.example.first_cafe_pos_saiful.ui.sell.SellScreen
import com.example.first_cafe_pos_saiful.ui.summary.SummaryScreen

private data class Tab(val route: String, val label: String, val icon: String)

private val tabs = listOf(
    Tab("sell", "Sell", "🛒"),
    Tab("orders", "Orders", "🧾"),
    Tab("summary", "Summary", "📊"),
    Tab("board", "Board", "📋"),
    Tab("debug", "Hooks", "🛠"),
)

@Composable
fun PosNavHost() {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Text(tab.icon) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = "sell", modifier = Modifier.padding(padding)) {
            composable("sell") { SellScreen(snackbar, onGoToPayment = { nav.navigate("payment/$it") { launchSingleTop = true } }) }
            composable("payment/{clientId}", arguments = listOf(navArgument("clientId") { type = NavType.StringType })) {
                PaymentScreen(snackbar, onDone = { nav.popBackStack("sell", inclusive = false) })
            }
            composable("orders") { OrdersScreen() }
            composable("summary") { SummaryScreen() }
            composable("board") { BoardScreen() }
            composable("debug") { DebugScreen(snackbar) }
        }
    }
}
