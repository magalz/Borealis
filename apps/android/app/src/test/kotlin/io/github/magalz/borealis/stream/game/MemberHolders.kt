package io.github.magalz.borealis.stream.game

import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

/**
 * The object that a test reads or writes the field [name] in: this one when it declares the field,
 * else the one object of the package [packageName] that a field of this one holds and that declares
 * it. It fails when no such object or more than one declares it, and when this one declares it and
 * a held object has a field of that name that can be written, which would be state with two homes.
 * A final field of that name in a held object is a reference to the value, not a second home. An
 * object declares a member only through its classes of the package [packageName].
 */
internal fun Any.fieldHolder(name: String, packageName: String): Any {
    val held = holders(packageName, name, Class<*>::getDeclaredFields)
    if (declared(packageName, name, Class<*>::getDeclaredFields) == null) {
        return only("field", name, held.keys)
    }
    val written = held.filterValues { !Modifier.isFinal((it as Field).modifiers) }.keys
    check(written.isEmpty()) {
        "The field $name has two homes: ${typeNames(listOf(this))} and ${typeNames(written)}"
    }
    return this
}

/** The object that a test calls the function [name] of, found as [fieldHolder] finds a field. */
internal fun Any.methodHolder(name: String, packageName: String): Any =
    if (declared(packageName, name, Class<*>::getDeclaredMethods) != null) {
        this
    } else {
        only("function", name, holders(packageName, name, Class<*>::getDeclaredMethods).keys)
    }

/**
 * The held objects of the package that declare [name], each once, with the member that each has.
 * Two objects that are equal are still two.
 */
private fun Any.holders(
    packageName: String,
    name: String,
    members: (Class<*>) -> Array<out Member>,
): Map<Any, Member> =
    javaClass.declaredFields
        .filterNot { Modifier.isStatic(it.modifiers) }
        .mapNotNull { it.apply { isAccessible = true }.get(this) }
        .filter { it !== this && it.javaClass.isIn(packageName) }
        .mapNotNull { held -> held.declared(packageName, name, members)?.let { held to it } }
        .toMap(IdentityHashMap())

/**
 * The instance member [name] that the class of this object or one above it declares, among those of
 * the package [packageName], or null.
 */
private fun Any.declared(
    packageName: String,
    name: String,
    members: (Class<*>) -> Array<out Member>,
): Member? =
    generateSequence<Class<*>>(javaClass) { it.superclass }
        .filter { it.isIn(packageName) }
        .flatMap { members(it).asSequence() }
        .firstOrNull { it.name == name && !Modifier.isStatic(it.modifiers) }

/** True when this class is of the package [packageName] itself, not of a subpackage. */
private fun Class<*>.isIn(packageName: String): Boolean =
    name.substringBeforeLast('.') == packageName

private fun only(kind: String, name: String, holders: Collection<Any>): Any {
    check(holders.size == 1) {
        "Expected one object with a $kind $name, found ${typeNames(holders)}"
    }
    return holders.single()
}

private fun typeNames(objects: Collection<Any>): List<String> =
    objects.map { it.javaClass.simpleName }.sorted()
