package io.github.antigravityisland.xposed

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe, ClassLoader-safe reflection cache keyed by `Class<*>` via `WeakHashMap`
 * so dynamically unloaded HyperOS plugin ClassLoaders can still be garbage-collected.
 * Negative lookups are cached with a sentinel object to prevent repeated class walks.
 */
object ReflectionCache {

    private val MISSING = Any()

    private val methodCache = Collections.synchronizedMap(
        WeakHashMap<Class<*>, ConcurrentHashMap<String, Any>>()
    )
    private val fieldCache = Collections.synchronizedMap(
        WeakHashMap<Class<*>, ConcurrentHashMap<String, Any>>()
    )

    fun findNoArgMethod(clazz: Class<*>, name: String): Method? =
        findMethod(clazz, "noarg:$name", includePublicInherited = false) {
            it.name == name && it.parameterCount == 0
        }

    fun findMethod(
        clazz: Class<*>,
        cacheKey: String,
        includePublicInherited: Boolean = false,
        predicate: (Method) -> Boolean,
    ): Method? {
        val classMap = classCache(methodCache, clazz)
        val cached = classMap[cacheKey]
        if (cached != null) {
            return if (cached === MISSING) null else cached as? Method
        }

        val resolved: Method? = runCatching {
            if (includePublicInherited) {
                clazz.methods.firstOrNull(predicate)?.apply { isAccessible = true }
            } else {
                var current: Class<*>? = clazz
                var found: Method? = null
                while (current != null && found == null) {
                    val methods = current.declaredMethods
                    for (i in methods.indices) {
                        val m = methods[i]
                        if (predicate(m)) {
                            m.isAccessible = true
                            found = m
                            break
                        }
                    }
                    current = current.superclass
                }
                found
            }
        }.getOrNull()

        classMap.putIfAbsent(cacheKey, resolved ?: MISSING)
        return resolved
    }

    fun findField(clazz: Class<*>, name: String): Field? {
        val classMap = classCache(fieldCache, clazz)
        val cached = classMap[name]
        if (cached != null) {
            return if (cached === MISSING) null else cached as? Field
        }

        val resolved: Field? = runCatching {
            var current: Class<*>? = clazz
            var found: Field? = null
            while (current != null && found == null) {
                val field = runCatching {
                    current.getDeclaredField(name).apply { isAccessible = true }
                }.getOrNull()
                if (field != null) {
                    found = field
                } else {
                    current = current.superclass
                }
            }
            found
        }.getOrNull()

        classMap.putIfAbsent(name, resolved ?: MISSING)
        return resolved
    }

    fun invokeNoArg(target: Any?, methodName: String): Any? {
        if (target == null) return null
        val method = findNoArgMethod(target.javaClass, methodName) ?: return null
        return runCatching { method.invoke(target) }.getOrNull()
    }

    fun readField(target: Any?, fieldName: String): Any? {
        if (target == null) return null
        val field = findField(target.javaClass, fieldName) ?: return null
        return runCatching { field.get(target) }.getOrNull()
    }

    fun clear() {
        methodCache.clear()
        fieldCache.clear()
    }

    private fun classCache(
        root: MutableMap<Class<*>, ConcurrentHashMap<String, Any>>,
        clazz: Class<*>,
    ): ConcurrentHashMap<String, Any> {
        synchronized(root) {
            return root.getOrPut(clazz) { ConcurrentHashMap() }
        }
    }
}
