package com.paperscrape.livewallpaper.location

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A field of a geocoding result sent as JSON `null` is no text: never the word "null" under a city's name (decision 165).
 * On the phone, because only the phone's `org.json` shows it: Android's `optString` turns a JSON `null` into "null", which
 * a blank check alone lets through, while the reference `org.json` of the JVM tests gives "" and cannot tell the two
 * readings apart.
 */
@RunWith(AndroidJUnit4::class)
class CityNullFieldsDeviceTest {
    @Test
    fun the_region_the_district_and_the_country_sent_as_null_are_read_as_absent() {
        val body = """
            {"results":[
              {"id":1,"name":"Milano","latitude":45.46427,"longitude":9.18951,
               "country_code":null,"country":null,"admin1":null,"admin2":null}
            ]}
        """.trimIndent()
        val city = CityGeocodingParser.parse(body)!!.single()
        assertEquals("Milano", city.name)
        assertNull(city.admin1)
        assertNull(city.admin2)
        assertNull(city.country)
    }

    @Test
    fun a_result_whose_name_is_null_is_left_out_as_one_with_no_name() {
        val body = """
            {"results":[
              {"id":1,"name":null,"latitude":45.46427,"longitude":9.18951,"country":"Italy"},
              {"id":2,"name":"Monza","latitude":45.58,"longitude":9.27,"country":"Italy","admin1":"Lombardy"}
            ]}
        """.trimIndent()
        val cities = CityGeocodingParser.parse(body)!!
        assertEquals(listOf("Monza"), cities.map { it.name })
        assertEquals("Lombardy", cities.single().admin1)
    }
}
