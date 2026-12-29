package sh.pcx.ashlar.inventories.testsupport

import kotlinx.coroutines.runBlocking
import sh.pcx.ashlar.inventories.internal.storage.Storage
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn

/**
 * [real] with every suspending call run to its end before it returns, so a coroutine on a test
 * scheduler never waits for another thread (a round of the scheduler completes within the call).
 */
fun blocking(real: Storage): Storage =
    Proxy.newProxyInstance(Storage::class.java.classLoader, arrayOf(Storage::class.java)) { _, method, args ->
        val arguments = args ?: emptyArray()
        if (method.parameterTypes.lastOrNull() == Continuation::class.java) {
            runBlocking { callSuspending(method, real, arguments) }
        } else {
            invoke(method, real, arguments)
        }
    } as Storage

private suspend fun callSuspending(method: Method, target: Any, args: Array<Any?>): Any? =
    suspendCoroutineUninterceptedOrReturn { continuation ->
        val withContinuation = args.copyOf()
        withContinuation[withContinuation.size - 1] = continuation
        invoke(method, target, withContinuation)
    }

private fun invoke(method: Method, target: Any, args: Array<Any?>): Any? = try {
    method.invoke(target, *args)
} catch (e: InvocationTargetException) {
    throw e.targetException
}
