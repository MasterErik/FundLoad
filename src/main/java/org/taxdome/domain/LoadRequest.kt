package org.taxdome.domain

import com.fasterxml.jackson.annotation.JsonFormat
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationContext
import com.fasterxml.jackson.databind.JsonDeserializer
import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import org.jetbrains.annotations.Nullable
import java.math.BigDecimal
import java.time.ZonedDateTime

/**
 * Класс, представляющий одну строку входящего JSON-файла.
 * Поля теперь строго типизированы.
 * Аннотации Jackson перенесены в первичный конструктор для корректной работы data class.
 */
data class LoadRequest(
    @JsonProperty("id")
    val id: Long?,

    @JsonProperty("customer_id")
    val customerId: Long?,

    // Используем кастомный десериализатор для обработки "$123.45"
    @JsonProperty("load_amount")
    @JsonDeserialize(using = MoneyDeserializer::class)
    val loadAmount: BigDecimal?,

    @JsonProperty("time")
    val time: ZonedDateTime?
)

/**
 * Десериализатор для валюты, убирающий символ '$'.
 */
class MoneyDeserializer : JsonDeserializer<BigDecimal>() {
    override fun deserialize(p: JsonParser, ctxt: DeserializationContext): BigDecimal {
        val value = p.valueAsString
        return BigDecimal(value.replace("$", ""))
    }
}

/**
 * Класс ответа.
 * Аннотация JsonFormat.Shape.STRING заставляет Jackson сериализовать числа в кавычках ("123"),
 * чтобы соответствовать требуемому формату вывода.
 */
data class LoadResponse(
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    val id: Long,

    @JsonProperty("customer_id")
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    val customerId: Long,

    val accepted: Boolean
)

data class CustomerLoadHistory(
    val time: ZonedDateTime,
    val amount: BigDecimal
)
