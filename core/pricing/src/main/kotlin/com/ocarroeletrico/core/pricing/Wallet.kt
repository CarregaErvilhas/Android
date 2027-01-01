package com.ocarroeletrico.core.pricing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class CardKind(val wire: String) {
    Ceme("ceme"), Direct("direct"), Adhoc("adhoc");

    companion object {
        fun fromWire(value: String?): CardKind = values().firstOrNull { it.wire == value } ?: Ceme
    }
}

/** A card, app or direct offer the person has. Kept encrypted on the phone; only CEME tariff ids go to ohmigo. */
data class WalletCard(
    val id: String,
    val label: String,
    val kind: CardKind = CardKind.Ceme,
    /** The CEME tariff id (`edp-mt-x`), for cards that are CEME tariffs. */
    val tariffId: String? = null,
    /** Marked by the person as theirs ("Com a tua carteira"). */
    val mine: Boolean = true,
)

/** "A Minha Carteira": which cards, apps and direct offers the driver has. */
class Wallet(cards: List<WalletCard> = emptyList()) {
    private val list = cards.toMutableList()
    val all: List<WalletCard> get() = list.toList()
    val size: Int get() = list.size

    fun add(card: WalletCard) {
        require(card.id.isNotBlank() && card.label.isNotBlank()) { "card id and label" }
        require(list.none { it.id == card.id }) { "duplicate card id ${card.id}" }
        list += card
    }

    fun remove(id: String): Boolean = list.removeAll { it.id == id }

    fun setMine(id: String, mine: Boolean): Boolean {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return false
        list[i] = list[i].copy(mine = mine)
        return true
    }

    fun rename(id: String, label: String): Boolean {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0 || label.isBlank()) return false
        list[i] = list[i].copy(label = label.trim())
        return true
    }

    /**
     * The tariff ids sent as `tariff_ids` to `POST /api/v1/quote`: the CEME cards the person marked
     * as theirs, at most 20 (the API limit). Direct offers and ad hoc prices are not tariffs.
     */
    fun myTariffIds(): List<String> =
        list.asSequence()
            .filter { it.mine && it.kind == CardKind.Ceme }
            .mapNotNull { it.tariffId?.takeIf { t -> t.isNotBlank() } }
            .distinct()
            .take(20)
            .toList()

    fun toJson(): String = buildJsonObject {
        put("schema", 1)
        put("cards", buildJsonArray {
            for (c in list) add(buildJsonObject {
                put("id", c.id)
                put("label", c.label)
                put("kind", c.kind.wire)
                c.tariffId?.let { put("tariffId", it) }
                put("mine", c.mine)
            })
        })
    }.toString()

    companion object {
        fun fromJson(json: String): Wallet {
            val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return Wallet()
            val cards = (root["cards"] as? JsonArray)?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val id = o.str("id") ?: return@mapNotNull null
                val label = o.str("label") ?: id
                WalletCard(
                    id = id,
                    label = label,
                    kind = CardKind.fromWire(o.str("kind")),
                    tariffId = o.str("tariffId"),
                    mine = o.bool("mine") ?: true,
                )
            }.orEmpty()
            return Wallet(cards)
        }

        private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.bool(key: String): Boolean? = (get(key) as? JsonPrimitive)?.booleanOrNull
    }
}
