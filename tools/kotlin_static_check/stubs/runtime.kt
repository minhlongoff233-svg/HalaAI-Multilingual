package androidx.compose.runtime

import kotlin.reflect.KProperty
import kotlinx.coroutines.CoroutineScope

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.TYPE, AnnotationTarget.TYPE_PARAMETER, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.CLASS)
annotation class Composable
annotation class Stable
annotation class Immutable

interface State<out T> { val value: T }
interface MutableState<T> : State<T> { override var value: T }
interface MutableFloatState : MutableState<Float> { var floatValue: Float }
interface MutableIntState : MutableState<Int> { var intValue: Int }

inline operator fun <T> State<T>.getValue(thisObj: Any?, property: KProperty<*>): T = value
inline operator fun <T> MutableState<T>.setValue(thisObj: Any?, property: KProperty<*>, value: T) { this.value = value }

fun <T> mutableStateOf(value: T): MutableState<T> = throw NotImplementedError()
fun mutableFloatStateOf(value: Float): MutableFloatState = throw NotImplementedError()
fun mutableIntStateOf(value: Int): MutableIntState = throw NotImplementedError()
fun <T> derivedStateOf(calculation: () -> T): State<T> = throw NotImplementedError()
fun <T> mutableStateListOf(vararg elements: T): MutableList<T> = throw NotImplementedError()

@Composable fun <T> remember(calculation: () -> T): T = throw NotImplementedError()
@Composable fun <T> remember(key1: Any?, calculation: () -> T): T = throw NotImplementedError()
@Composable fun <T> remember(key1: Any?, key2: Any?, calculation: () -> T): T = throw NotImplementedError()
@Composable fun <T> remember(key1: Any?, key2: Any?, key3: Any?, calculation: () -> T): T = throw NotImplementedError()
@Composable fun <T> rememberUpdatedState(newValue: T): State<T> = throw NotImplementedError()
@Composable fun rememberCoroutineScope(): CoroutineScope = throw NotImplementedError()

@Composable fun LaunchedEffect(key1: Any?, block: suspend CoroutineScope.() -> Unit) {}
@Composable fun LaunchedEffect(key1: Any?, key2: Any?, block: suspend CoroutineScope.() -> Unit) {}
@Composable fun LaunchedEffect(key1: Any?, key2: Any?, key3: Any?, block: suspend CoroutineScope.() -> Unit) {}
@Composable fun SideEffect(effect: () -> Unit) {}

interface DisposableEffectResult
class DisposableEffectScope { fun onDispose(onDisposeEffect: () -> Unit): DisposableEffectResult = throw NotImplementedError() }
@Composable fun DisposableEffect(key1: Any?, effect: DisposableEffectScope.() -> DisposableEffectResult) {}
@Composable fun DisposableEffect(key1: Any?, key2: Any?, effect: DisposableEffectScope.() -> DisposableEffectResult) {}

class ProvidedValue<T>
abstract class CompositionLocal<T> { @get:Composable val current: T get() = throw NotImplementedError() }
abstract class ProvidableCompositionLocal<T> : CompositionLocal<T>() { infix fun provides(value: T): ProvidedValue<T> = throw NotImplementedError() }
fun <T> staticCompositionLocalOf(defaultFactory: () -> T): ProvidableCompositionLocal<T> = throw NotImplementedError()
fun <T> compositionLocalOf(defaultFactory: () -> T): ProvidableCompositionLocal<T> = throw NotImplementedError()
@Composable fun CompositionLocalProvider(vararg values: ProvidedValue<*>, content: @Composable () -> Unit) {}
