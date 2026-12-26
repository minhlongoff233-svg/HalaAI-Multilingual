package androidx.navigation

class PopUpToBuilder { var inclusive: Boolean = false; var saveState: Boolean = false }
class NavOptionsBuilder {
    var launchSingleTop: Boolean = false
    var restoreState: Boolean = false
    fun popUpTo(route: String, popUpToBuilder: PopUpToBuilder.() -> Unit = {}) {}
    fun popUpTo(id: Int, popUpToBuilder: PopUpToBuilder.() -> Unit = {}) {}
}
open class NavController {
    fun navigate(route: String, builder: NavOptionsBuilder.() -> Unit = {}) {}
    fun popBackStack(): Boolean = true
    fun popBackStack(route: String, inclusive: Boolean, saveState: Boolean = false): Boolean = true
}
class NavHostController : NavController()
