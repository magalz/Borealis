package io.github.magalz.borealis.stream.game

import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Modifier

/**
 * The object that a test reads or writes the field [name] in: this one when it declares the field,
 * else the one object of the package [packageName] that a field of this one holds and that declares
 * it. It fails when no such object or more than one declares it, and when this one declares it and
 * a held object has a field of that name that can be written, which would be state with two homes.
 * A final field of that name in a held object is a reference to the value, not a second home.
 */
internal fun Any.fieldHolder(name: String, packageName: String): Any {
    val held = holders(packageName, name, Class<*>::getDeclaredFields)
    if (declared(name, Class<*>::getDeclaredFields) == null) return only("field", name, held.keys)
    val written = held.filterValues { !Modifier.isFinal((it as Field).modifiers) }.keys
    check(written.isEmpty()) {
        "The field $name has two homes: ${typeNames(listOf(this))} and ${typeNames(written)}"
    }
    return this
}

/** The object that a test calls the function [name] of, found as [fieldHolder] finds a field. */
internal fun Any.methodHolder(name: String, packageName: String): Any =
    if (declared(name, Class<*>::getDeclaredMethods) != null) {
        this
    } else {
        only("function", name, holders(packageName, name, Class<*>::getDeclaredMethods).keys)
    }

/**
 * The held objects of the package that declare [name], each once, with the member that each has.
 */
private fun Any.holders(
    packageName: String,
    name: String,
    members: (Class<*>) -> Array<out Member>,
): Map<Any, Member> {
    val found = mutableListOf<Pair<Any, Member>>()
    for (field in javaClass.declaredFields) {
        if (Modifier.isStatic(field.modifiers)) continue
        val held = field.apply { isAccessible = true }.get(this) ?: continue
        if (held === this || held.javaClass.name.substringBeforeLast('.') != packageName) continue
        if (found.any { it.first === held }) continue
        val member = held.declared(name, members) ?: continue
        found += held to member
    }
    return found.toMap()
}

/** The instance member [name] that the class of this object or one above it declares, or null. */
private fun Any.declared(name: String, members: (Class<*>) -> Array<out Member>): Member? =
    generateSequence<Class<*>>(javaClass) { it.superclass }
        .flatMap { members(it).asSequence() }
        .firstOrNull { it.name == name && !Modifier.isStatic(it.modifiers) }

private fun only(kind: String, name: String, holders: Collection<Any>): Any {
    check(holders.size == 1) {
        "Expected one object with a $kind $name, found ${typeNames(holders)}"
    }
    return holders.single()
}

private fun typeNames(objects: Collection<Any>): List<String> = objects.map {
    it.javaClass.simpleName
}
