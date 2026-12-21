package dev.natiyoni.tena.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.natiyoni.tena.R
import dev.natiyoni.tena.TenaApp
import kotlinx.serialization.Serializable

@Serializable object ChildrenRoute
@Serializable object GuidanceRoute
@Serializable object SyncRoute
@Serializable data class ChildRoute(val id: String)
@Serializable data class ChildFormRoute(val id: String? = null)
@Serializable data class VisitFormRoute(val childId: String, val ageMonths: Int)

private data class Tab(val route: Any, val label: Int, val icon: Int)

private val tabs = listOf(
    Tab(ChildrenRoute, R.string.nav_children, R.drawable.ic_people),
    Tab(GuidanceRoute, R.string.nav_guidance, R.drawable.ic_book),
    Tab(SyncRoute, R.string.nav_sync, R.drawable.ic_sync),
)

@Composable
fun TenaUi(app: TenaApp) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val onTab = tabs.any { entry?.destination?.hasRoute(it.route::class) == true }
    val back: () -> Unit = { nav.popBackStack() }

    Scaffold(
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        bottomBar = {
            if (onTab) NavigationBar {
                for (tab in tabs) NavigationBarItem(
                    selected = entry?.destination?.hasRoute(tab.route::class) == true,
                    onClick = {
                        nav.navigate(tab.route) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                    label = { Text(stringResource(tab.label)) },
                )
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = ChildrenRoute, modifier = Modifier.padding(padding)) {
            composable<ChildrenRoute> {
                ChildrenScreen(app, onOpen = { nav.navigate(ChildRoute(it)) }, onAdd = { nav.navigate(ChildFormRoute()) }, onSync = { nav.navigate(SyncRoute) })
            }
            composable<GuidanceRoute> { GuidanceScreen(app) }
            composable<SyncRoute> { SyncScreen(app) }
            composable<ChildRoute> {
                val id = it.toRoute<ChildRoute>().id
                ChildScreen(app, id, onBack = back, onEdit = { nav.navigate(ChildFormRoute(id)) }, onVisit = { age -> nav.navigate(VisitFormRoute(id, age)) })
            }
            composable<ChildFormRoute> {
                val id = it.toRoute<ChildFormRoute>().id
                ChildFormScreen(app, id, onBack = back, onSaved = { saved ->
                    nav.popBackStack()
                    if (id == null) nav.navigate(ChildRoute(saved))
                })
            }
            composable<VisitFormRoute> {
                val route = it.toRoute<VisitFormRoute>()
                VisitFormScreen(app, route.childId, route.ageMonths, onBack = back, onSaved = back)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) = TopAppBar(
    title = { Text(title) },
    navigationIcon = {
        if (onBack != null) IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
    },
    actions = actions,
)
