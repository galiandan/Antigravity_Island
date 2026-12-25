package io.github.antigravityisland.xposed

import android.util.Log
import io.github.antigravityisland.core.Constants
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.util.Collections

/**
 * Pure libxposed API 102 reflection & hook utilities.
 * Zero dependency on legacy `de.robv.android.xposed.*` APIs.
 */
object HookHelper {

    private val handles = Collections.synchronizedList(ArrayList<XposedInterface.HookHandle>())

    fun findClassOrNull(cl: ClassLoader, className: String): Class<*>? =
        runCatching { cl.loadClass(className) }.getOrNull()

    fun hookMethod(
        module: XposedModule,
        method: Executable,
        id: String,
        priority: Int = XposedInterface.PRIORITY_DEFAULT,
        interceptor: XposedInterface.Hooker,
    ): XposedInterface.HookHandle? {
        return runCatching {
            val handle = module.hook(method)
                .setId(id)
                .setPriority(priority)
                .setExceptionMode(XposedInterface.ExceptionMode.DEFAULT)
                .intercept(interceptor)
            handles.add(handle)
            handle
        }.onFailure { t ->
            module.log(Log.WARN, Constants.LOG_TAG, "hook_fail id=$id target=$method", t)
        }.getOrNull()
    }

    fun hookAllMethods(
        module: XposedModule,
        clazz: Class<*>,
        methodName: String,
        idPrefix: String,
        interceptor: XposedInterface.Hooker,
    ): Int {
        var count = 0
        val methods = runCatching { clazz.declaredMethods }.getOrNull() ?: return 0
        methods.forEachIndexed { idx, method ->
            if (method.name == methodName) {
                val id = "$idPrefix:${method.parameterTypes.size}:$idx"
                if (hookMethod(module, method, id, interceptor = interceptor) != null) {
                    count++
                }
            }
        }
        return count
    }

    fun hookAllConstructors(
        module: XposedModule,
        clazz: Class<*>,
        idPrefix: String,
        interceptor: XposedInterface.Hooker,
    ): Int = hookAllConstructorsReturningHandles(module, clazz, idPrefix, interceptor).size

    fun hookAllConstructorsReturningHandles(
        module: XposedModule,
        clazz: Class<*>,
        idPrefix: String,
        interceptor: XposedInterface.Hooker,
    ): List<XposedInterface.HookHandle> {
        val result = ArrayList<XposedInterface.HookHandle>()
        val ctors = runCatching { clazz.declaredConstructors }.getOrNull() ?: return result
        ctors.forEachIndexed { idx, ctor ->
            runCatching { ctor.isAccessible = true }
            val id = "$idPrefix:${ctor.parameterTypes.size}:$idx"
            hookMethod(module, ctor, id, interceptor = interceptor)?.let(result::add)
        }
        return result
    }

    fun unhookHandles(targets: Collection<XposedInterface.HookHandle>) {
        if (targets.isEmpty()) return
        synchronized(handles) {
            handles.removeAll(targets.toSet())
        }
        targets.forEach { h -> runCatching { h.unhook() } }
    }

    fun unhookAll() {
        val snapshot = synchronized(handles) {
            val copy = handles.toList()
            handles.clear()
            copy
        }
        snapshot.forEach { h -> runCatching { h.unhook() } }
    }
}
