package com.animeh.app.ui.screens.shorts

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import com.animeh.app.ui.navigation.Routes

/**
 * A feed over a fixed list: one video from a /tok/ link, or a grid's videos.
 * No tabs and no paging; the source comes from the route (slug) or from
 * [TokFeedHandoff] (grid), read by the view model.
 */
@Composable
fun TokSingleFeed(navController: NavHostController) {
    ShortsScreen(
        onBack = {
            if (!navController.popBackStack()) navController.navigate(Routes.SHORTS)
        },
        onOpenTag = { navController.navigate(Routes.shortsTag(it)) },
        onOpenSound = { navController.navigate(Routes.shortsSound(it)) },
        onOpenCreator = { navController.navigate(Routes.shortsCreator(it)) },
        onSearch = { navController.navigate(Routes.SHORTS_SEARCH) },
        onStitch = { navController.navigate(Routes.tokStitch(it)) },
        onGhostFeed = {
            navController.navigate(Routes.SHORTS) {
                popUpTo(Routes.SHORTS_SINGLE) { inclusive = true }
            }
        },
    )
}
