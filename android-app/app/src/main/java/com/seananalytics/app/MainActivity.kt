package com.seananalytics.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.seananalytics.app.ui.CommodityPcaScreen
import com.seananalytics.app.ui.CommodityPcaViewModel
import com.seananalytics.app.ui.MarketsScreen
import com.seananalytics.app.ui.MarketsViewModel
import com.seananalytics.app.ui.theme.ElectricBlue
import com.seananalytics.app.ui.theme.NavyBackground
import com.seananalytics.app.ui.theme.NavySurface
import com.seananalytics.app.ui.theme.SeanAnalyticsTheme
import com.seananalytics.app.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
    commodityPcaViewModel: CommodityPcaViewModel = viewModel()
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        containerColor = NavyBackground,
        bottomBar = {
            NavigationBar(containerColor = NavySurface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.ShowChart, contentDescription = "Markets") },
                    label = { Text("Markets") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = ElectricBlue,
                        selectedTextColor = ElectricBlue,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary,
                        indicatorColor = ElectricBlue.copy(alpha = 0.16f)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.Insights, contentDescription = "Commodity PCA") },
                    label = { Text("Commodity PCA") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = ElectricBlue,
                        selectedTextColor = ElectricBlue,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary,
                        indicatorColor = ElectricBlue.copy(alpha = 0.16f)
                    )
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> MarketsScreen(
                viewModel = marketsViewModel,
                modifier = Modifier.padding(innerPadding)
            )

            else -> CommodityPcaScreen(
                viewModel = commodityPcaViewModel,
                modifier = Modifier.padding(innerPadding)
            )
        }
    }
}
