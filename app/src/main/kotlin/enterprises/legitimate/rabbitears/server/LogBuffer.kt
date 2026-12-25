package enterprises.legitimate.rabbitears.server

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** The last [capacity] lines the server wrote, oldest first. */
class LogBuffer(private val capacity: Int = 500) {
    private val mutable = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = mutable

    fun add(line: String) = mutable.update { (it + line).takeLast(capacity) }
}
