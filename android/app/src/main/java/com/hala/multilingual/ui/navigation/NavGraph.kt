package com.hala.multilingual.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.hala.multilingual.data.local.CourseEntity
import com.hala.multilingual.ui.LocalContainer
import com.hala.multilingual.ui.components.HalaBackground
import com.hala.multilingual.ui.screens.ConversationScreen
import com.hala.multilingual.ui.screens.CoursesScreen
import com.hala.multilingual.ui.screens.DictionaryScreen
import com.hala.multilingual.ui.screens.HomeScreen
import com.hala.multilingual.ui.screens.LanguageSelectScreen
import com.hala.multilingual.ui.screens.LessonDetailScreen
import com.hala.multilingual.ui.screens.LessonsScreen
import com.hala.multilingual.ui.screens.LevelsScreen
import com.hala.multilingual.ui.screens.LoginScreen
import com.hala.multilingual.ui.screens.PronunciationScreen
import com.hala.multilingual.ui.screens.ProgressScreen
import com.hala.multilingual.ui.screens.QuizScreen
import com.hala.multilingual.ui.screens.SettingsScreen
import com.hala.multilingual.ui.screens.TeacherScreen
import com.hala.multilingual.ui.screens.VideoLessonScreen
import com.hala.multilingual.ui.theme.HalaColors

object Routes {
    const val LOGIN = "login"
    const val ONBOARD = "onboard"
    const val HOME = "home"
    const val LANGUAGES = "languages"
    const val COURSES = "courses"
    const val LEVELS = "levels/{courseId}"
    const val LESSONS = "lessons"
    const val LESSON = "lesson/{id}"
    const val VIDEO = "video/{id}"
    const val DICTIONARY = "dictionary"
    const val PRONUNCIATION = "pronunciation/{id}"
    const val CONVERSATION = "conversation"
    const val QUIZ = "quiz/{id}"
    const val PROGRESS = "progress"
    const val SETTINGS = "settings"
    const val TEACHER = "teacher"

    fun levels(courseId: Long) = "levels/$courseId"
    fun lesson(id: String) = "lesson/$id"
    fun video(id: String) = "video/$id"
    fun quiz(id: String) = "quiz/$id"

    /** [id] = mã bài học, hoặc "auto" để luyện với bài được gợi ý. */
    fun pronunciation(id: String = "auto") = "pronunciation/$id"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Trang chủ", Icons.Rounded.Home),
    Tab(Routes.LESSONS, "Bài học", Icons.Rounded.School),
    Tab(Routes.CONVERSATION, "Hội thoại", Icons.Rounded.Forum),
    Tab(Routes.DICTIONARY, "Từ điển", Icons.AutoMirrored.Rounded.MenuBook),
    Tab(Routes.PROGRESS, "Tiến độ", Icons.Rounded.BarChart),
)

@Composable
fun HalaNavHost() {
    val container = LocalContainer.current
    val settings by container.settings.flow.collectAsStateWithLifecycle(initialValue = container.cfg)
    val courses: List<CourseEntity>? by container.learn.courses.collectAsStateWithLifecycle(initialValue = null)
    HalaBackground {
        val loaded = courses
        if (loaded == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = HalaColors.Cyan)
            }
        } else {
            MainScaffold(canUse = settings.canUseApp, noCourses = loaded.isEmpty())
        }
    }
}

@Composable
private fun MainScaffold(canUse: Boolean, noCourses: Boolean) {
    val nav = rememberNavController()
    val start = remember {
        when {
            !canUse -> Routes.LOGIN
            noCourses -> Routes.ONBOARD
            else -> Routes.HOME
        }
    }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    // Đăng xuất → về màn hình đăng nhập; đăng nhập/chế độ khách xong → vào ứng dụng.
    LaunchedEffect(canUse) {
        val current = nav.currentDestination?.route
        if (!canUse && current != Routes.LOGIN) {
            nav.navigate(Routes.LOGIN) { popUpTo(0) { inclusive = true } }
        } else if (canUse && current == Routes.LOGIN) {
            nav.navigate(if (noCourses) Routes.ONBOARD else Routes.HOME) { popUpTo(0) { inclusive = true } }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar(containerColor = Color(0xEB071544), tonalElevation = 0.dp) {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(Routes.HOME) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, fontSize = 11.sp, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color(0xFF00212B),
                                selectedTextColor = HalaColors.Cyan,
                                indicatorColor = HalaColors.Cyan,
                                unselectedIconColor = HalaColors.TextDim,
                                unselectedTextColor = HalaColors.TextDim,
                            ),
                        )
                    }
                }
            }
        },
    ) { inner ->
        NavHost(
            navController = nav,
            startDestination = start,
            modifier = Modifier.padding(inner).consumeWindowInsets(inner),
        ) {
            composable(Routes.LOGIN) { LoginScreen() }
            composable(Routes.ONBOARD) {
                LanguageSelectScreen(
                    onboarding = true,
                    onBack = null,
                    onDone = { nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } } },
                )
            }
            composable(Routes.LANGUAGES) {
                LanguageSelectScreen(onboarding = false, onBack = { nav.popBackStack() }, onDone = { nav.popBackStack() })
            }
            composable(Routes.HOME) { HomeScreen(nav) }
            composable(Routes.COURSES) { CoursesScreen(nav) }
            composable(
                Routes.LEVELS,
                arguments = listOf(navArgument("courseId") { type = NavType.LongType }),
            ) { LevelsScreen(nav, it.arguments?.getLong("courseId") ?: 0L) }
            composable(Routes.LESSONS) { LessonsScreen(nav) }
            composable(Routes.LESSON, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                LessonDetailScreen(nav, it.arguments?.getString("id").orEmpty())
            }
            composable(Routes.VIDEO, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                VideoLessonScreen(nav, it.arguments?.getString("id").orEmpty())
            }
            composable(Routes.DICTIONARY) { DictionaryScreen(nav) }
            composable(Routes.PRONUNCIATION, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                PronunciationScreen(nav, it.arguments?.getString("id").orEmpty())
            }
            composable(Routes.CONVERSATION) { ConversationScreen(nav) }
            composable(Routes.QUIZ, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                QuizScreen(nav, it.arguments?.getString("id").orEmpty())
            }
            composable(Routes.PROGRESS) { ProgressScreen(nav) }
            composable(Routes.SETTINGS) { SettingsScreen(nav) }
            composable(Routes.TEACHER) { TeacherScreen(nav) }
        }
    }
}

/** Mở một màn hình dạng tab (giữ trạng thái, không chồng nhiều bản). */
fun NavHostController.openTab(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
