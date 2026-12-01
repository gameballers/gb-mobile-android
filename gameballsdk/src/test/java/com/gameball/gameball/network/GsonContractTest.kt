package com.gameball.gameball.network

import com.gameball.gameball.model.enums.PushProvider
import com.gameball.gameball.model.request.CustomerAttributes
import com.gameball.gameball.model.request.Event
import com.gameball.gameball.model.request.InitializeCustomerRequest
import com.gameball.gameball.model.response.BaseResponse
import com.gameball.gameball.model.response.ClientBotSettings
import com.gameball.gameball.model.response.InitializeCustomerResponse
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Pins the JSON the SDK's own Gson writes and reads, so a Gson upgrade can't change it unnoticed
@RunWith(RobolectricTestRunner::class)
class GsonContractTest {

    private val gson = Network.getInstance().gson

    @Test
    fun `the customer request keeps its JSON names`() {
        val request = InitializeCustomerRequest.builder()
            .customerId("c1")
            .deviceToken("token")
            .pushProvider(PushProvider.Firebase)
            .referralCode("ref")
            .email("a@b.co")
            .mobile("+201000000000")
            .customerAttributes(
                CustomerAttributes.builder()
                    .displayName("Ann")
                    .firstName("A")
                    .lastName("N")
                    .email("a@b.co")
                    .gender("F")
                    .mobile("+201000000000")
                    .dateOfBirth("1990-01-01")
                    .joinDate("2020-01-01")
                    .preferredLanguage("en")
                    .addCustomAttribute("tier", "gold")
                    .addAdditionalAttribute("source", "app")
                    .build()
            )
            .build()

        val json = gson.toJsonTree(request).asJsonObject

        assertEquals(
            setOf("customerId", "deviceToken", "pushServiceProvider", "osType", "customerAttributes", "referrerCode", "email", "mobile", "guest"),
            json.keySet()
        )
        assertEquals("Firebase", json["pushServiceProvider"].asString)
        assertEquals(false, json["guest"].asBoolean)
        val attributes = json.getAsJsonObject("customerAttributes")
        assertEquals(
            setOf("displayName", "firstName", "lastName", "email", "gender", "mobile", "dateOfBirth", "joinDate", "preferredLanguage", "channel", "source", "custom"),
            attributes.keySet()
        )
        assertEquals("gold", attributes.getAsJsonObject("custom")["tier"].asString)
    }

    @Test
    fun `the event request keeps its JSON names`() {
        val event = Event.builder()
            .customerId("c1")
            .email("a@b.co")
            .mobile("+201000000000")
            .eventName("purchase")
            .eventMetaData("amount", 3)
            .eventMetaData("vip", true)
            .build()

        val json = gson.toJsonTree(event).asJsonObject

        assertEquals(setOf("events", "customerId", "mobile", "email"), json.keySet())
        val metadata = json.getAsJsonObject("events").getAsJsonObject("purchase")
        assertEquals(3, metadata["amount"].asInt)
        assertEquals(true, metadata["vip"].asBoolean)
    }

    @Test
    fun `dates are written with the SDK date format`() {
        val date = Date(1_700_000_000_000)

        val json = gson.toJson(mapOf("when" to date))

        val expected = SimpleDateFormat("MM/dd/yyyy HH:mm:ss a", Locale.US).format(date)
        assertEquals("""{"when":"$expected"}""", json)
    }

    @Test
    fun `bot settings are read from their JSON names`() {
        val body = """{"response":{"botMainColor":"#5745CC","rankPointsName":"Rank","walletPointsName":"Points"},"success":true}"""

        val parsed: BaseResponse<ClientBotSettings> =
            gson.fromJson(body, object : TypeToken<BaseResponse<ClientBotSettings>>() {}.type)

        assertEquals(true, parsed.isSuccess)
        assertEquals("#5745CC", parsed.response.botMainColor)
        assertEquals("Rank", parsed.response.rankPointsName)
        assertEquals("Points", parsed.response.walletPointsName)
    }

    @Test
    fun `the customer response is read from its JSON name`() {
        val parsed = gson.fromJson("""{"gameballId":"gb-1"}""", InitializeCustomerResponse::class.java)

        assertEquals("gb-1", parsed.gameballId)
    }
}
