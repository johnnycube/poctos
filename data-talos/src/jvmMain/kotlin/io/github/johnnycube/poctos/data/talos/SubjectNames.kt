package io.github.johnnycube.poctos.data.talos

import org.bouncycastle.asn1.ASN1BMPString
import org.bouncycastle.asn1.ASN1Encodable
import org.bouncycastle.asn1.ASN1IA5String
import org.bouncycastle.asn1.ASN1NumericString
import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.asn1.ASN1PrintableString
import org.bouncycastle.asn1.ASN1T61String
import org.bouncycastle.asn1.ASN1UTF8String
import org.bouncycastle.asn1.x500.X500Name

/**
 * The names in a certificate as Go's `crypto/x509` reads them (`parseName`, `readASN1Any` and `parseASN1String`), since
 * Talos takes the roles from what Go gives it. A role poctos reads and Go does not would be a wrong word about the key.
 *
 * `IETFUtils.valueToString` is for names written as text: it puts a backslash before a blank at either end and before a
 * comma or a plus, so `" os:admin"` was no role to poctos (P2-32).
 */
internal object SubjectNames {
    /**
     * The attributes of [name] that are text, one by one, whatever else stands in the same part of the name. Throws when
     * a text holds what its type does not allow: Go refuses such a certificate as a whole, whichever attribute it is.
     */
    fun attributes(name: X500Name): List<Pair<ASN1ObjectIdentifier, String>> =
        name.rdNs.flatMap { it.typesAndValues.toList() }.mapNotNull { part -> text(part.value)?.let { part.type to it } }

    /** Null for a value of any other type, a string of another type included: Go keeps no text of it. */
    private fun text(value: ASN1Encodable): String? = when (value) {
        // Bouncy Castle throws for what is not UTF-8.
        is ASN1UTF8String -> value.string
        is ASN1PrintableString -> value.string.also { text -> require(text.all(::isPrintable)) { "not printable" } }
        is ASN1IA5String -> value.string.also { text -> require(text.all { it.code < ASCII_END }) { "not ASCII" } }
        is ASN1NumericString -> value.string.also { text -> require(text.all { it in '0'..'9' || it == ' ' }) { "not numeric" } }
        // Read as Latin-1, as Go does.
        is ASN1T61String -> value.string
        // Go takes one null character off the end, a terminator.
        is ASN1BMPString -> value.string.removeSuffix("\u0000").also { text -> require(text.none(::isNoCharacter)) { "not BMP" } }
        else -> null
    }

    /** With the two signs the type does not have and Go allows: `*` and `&`. */
    private fun isPrintable(sign: Char): Boolean =
        sign in 'a'..'z' || sign in 'A'..'Z' || sign in '0'..'9' || sign in " '()+,-./:=?*&"

    /** Half of a pair, or one of Unicode's noncharacters that Go refuses. */
    private fun isNoCharacter(sign: Char): Boolean = sign.isSurrogate() || sign in '\uFDD0'..'\uFDEF' || sign >= '\uFFFE'

    private const val ASCII_END = 0x80
}
