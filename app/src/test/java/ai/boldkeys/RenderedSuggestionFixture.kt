package ai.boldkeys

import android.view.inputmethod.InputConnection
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter.from

internal fun renderTestSuggestions(service: BoldKeysService, editor: InputConnection, words: List<String>) {
    val target = ReflectionHelpers.callInstanceMethod<Any>(service, "suggestionTarget", from(InputConnection::class.java, editor))
    ReflectionHelpers.callInstanceMethod<Unit>(service, "publishSuggestions", from(List::class.java, words), from(target.javaClass, target))
}
