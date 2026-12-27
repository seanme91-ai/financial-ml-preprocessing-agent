package com.seananalytics.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.seananalytics.app.ui.AiTrendsScreen
import com.seananalytics.app.ui.AiTrendsViewModel
import com.seananalytics.app.ui.GlobalEconomyScreen
import com.seananalytics.app.ui.GlobalEconomyViewModel
import com.seananalytics.app.ui.MacroRegimeScreen
import com.seananalytics.app.ui.MacroRegimeViewModel
import com.seananalytics.app.ui.MarketsScreen
import com.seananalytics.app.ui.MarketsViewModel
import com.seananalytics.app.ui.PortfolioScreen
import com.seananalytics.app.ui.PortfolioViewModel
import com.seananalytics.app.ui.YieldCurveScreen
import com.seananalytics.app.ui.YieldCurveViewModel
import com.seananalytics.app.ui.theme.ElectricBlue
import com.seananalytics.app.ui.theme.NavyBackground
import com.seananalytics.app.ui.theme.NavySurface
import com.seananalytics.app.ui.theme.SeanAnalyticsTheme
import com.seananalytics.app.ui.theme.TextSecondary
import com.seananalytics.app.update.AppUpdateDialog
import com.seananalytics.app.update.UpdateViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            SeanAnalyticsTheme {
                SeanAnalyticsRoot()
            }
        }
    }
}

@Composable
fun SeanAnalyticsRoot(
    marketsViewModel: MarketsViewModel = viewModel(),
    yieldCurveViewModel: YieldCurveViewModel = viewModel(),
    macroRegimeViewModel: MacroRegimeViewModel = viewModel(),
    aiTrendsViewModel: AiTrendsViewModel = viewModel(),
    globalEconomyViewModel: GlobalEconomyViewModel = viewModel(),
    portfolioViewModel: PortfolioViewModel = viewModel(),
    updateViewModel: UpdateViewModel = viewModel()
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val updateState by updateViewModel.uiState.collectAsState()

    AppUpdateDialog(
        state = updateState,
        onDismiss = { updateViewModel.dismissDialog() },
        onCheckAgain = { updateViewModel.checkForUpdates(openDialog = true) },
        onDownloadAndInstall = { updateViewModel.downloadAndInstall() },
        onRetryInstall = { updateViewModel.retryInstallDownloadedApk() },
        onOpenSettings = { updateViewModel.openInstallPermissionSettings() },
        onOpenInBrowser = { updateViewModel.openInBrowser() }
    )

    val navColors = NavigationBarItemDefaults.colors(
        selectedIconColor = ElectricBlue,
        selectedTextColor = ElectricBlue,
        unselectedIconColor = TextSecondary,
        unselectedTextColor = TextSecondary,
        indicatorColor = ElectricBlue.copy(alpha = 0.16f)
    )

    Scaffold(
        containerColor = NavyBackground,
        bottomBar = {
            NavigationBar(containerColor = NavySurface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.ShowChart, contentDescription = "Markets") },
                    label = { Text("Markets", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.Timeline, contentDescription = "Yield Curves") },
                    label = { Text("Yields", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Hub, contentDescription = "Macro Regime Network") },
                    label = { Text("Regime", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = "World AI Trends") },
                    label = { Text("AI", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Rounded.Public, contentDescription = "Global Economy") },
                    label = { Text("Economy", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    colors = navColors
                )
                NavigationBarItem(
                    selected = selectedTab == 5,
                    onClick = { selectedTab = 5 },
                    icon = { Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = "Portfolio") },
                    label = { Text("Portfolio", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    colors = navColors
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> MarketsScreen(
                viewModel = marketsViewModel,
                updateAvailable = updateState.updateAvailable,
                onUpdateClick = { updateViewModel.openDialog() },
                modifier = Modifier.padding(innerPadding)
            )

            1 -> YieldCurveScreen(
                viewModel = yieldCurveViewModel,
                updateAvailable = updateState.updateAvailable,
                onUpdateClick = { updateViewModel.openDialog() },
                modifier = Modifier.padding(innerPadding)
            )

            2 -> MacroRegimeScreen(
                viewModel = macroRegimeViewModel,
                updateAvailable = updateState.updateAvailable,
                onUpdateClick = { updateViewModel.openDialog() },
                modifier = Modifier.padding(innerPadding)
            )

            3 -> AiTrendsScreen(
                viewModel = aiTrendsViewModel,
                updateAvailable = updateState.updateAvailable,
                onUpdateClick = { updateViewModel.openDialog() },
                modifier = Modifier.padding(innerPadding)
            )

            4 -> GlobalEconomyScreen(
                viewModel = globalEconomyViewModel,
                updateAvailable = updateState.updateAvailable,
                onUpdateClick = { updateViewModel.openDialog() },
                modifier = Modifier.padding(innerPadding)
            )

            else -> PortfolioScreen(
                viewModel = portfolioViewModel,
                updateAvailable = updateState.updateAvailable,
                onUpdateClick = { updateViewModel.openDialog() },
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}
