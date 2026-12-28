package com.example.agenticcar.ui.diary

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.foundation.layout.Column
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.MaintenanceItemEntity
import com.example.agenticcar.data.db.ServiceEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "pt-rBR-w360dp-h780dp-xxhdpi", application = Application::class)
class DiaryDialogsTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** Another test in the same process may have left the app in English. */
    @Before
    fun portuguese() {
        Texts.language = Language.PORTUGUESE
        Units.system = UnitSystem.METRIC
        Units.country = "BR"
    }

    private fun type(field: String, text: String) = compose.onNodeWithText(field).performScrollTo().performTextReplacement(text)

    private fun show(form: @Composable () -> Unit) = compose.setContent { CompositionLocalProvider(LocalFormsInline provides true, form) }

    private fun save() = compose.onNodeWithText("Salvar")

    @Test
    fun odometer_readsBrazilianNumbers() {
        var saved: Double? = null
        show { OdometerDialog(null, {}) { saved = it } }
        save().assertIsNotEnabled()
        type("Quilômetros", "214.700")
        save().assertIsEnabled().performClick()
        assertEquals(214_700.0, saved!!, 0.0)
    }

    @Test
    fun fueling_needsAllThreeNumbers() {
        var saved: FuelingEntity? = null
        show { FuelingDialog(214_700.4, null, {}) { saved = it } }
        type("Litros", "61,5")
        save().assertIsNotEnabled()
        type("Preço por litro (R$)", "6,39")
        compose.onNodeWithText("Enchi o tanque").performScrollTo().performClick()
        save().assertIsEnabled().performClick()
        saved!!.run {
            assertEquals(214_700.0, km, 0.0)
            assertEquals(61.5, litres, 0.0)
            assertEquals(6.39, pricePerL, 0.0)
            assertTrue(!fullTank)
        }
    }

    @Test
    fun service_belongsToItsItem() {
        var saved: ServiceEntity? = null
        show { ServiceDialog(MaintenanceItemEntity(7, "Velas"), 214_700.0, {}) { saved = it } }
        type("Custo (R$)", "abc")
        save().assertIsNotEnabled()
        type("Custo (R$)", "1.234,50")
        save().performClick()
        saved!!.run {
            assertEquals(7L, itemId)
            assertEquals("Velas", title)
            assertEquals(1_234.5, cost!!, 0.0)
            assertEquals(null, part)
        }
    }

    @Test
    fun item_intervalsAreOptional() {
        var saved: Triple<String, Int?, Int?>? = null
        show { ItemDialog(null, {}, null) { name, km, months -> saved = Triple(name, km, months) } }
        type("Nome", "Óleo")
        type("Trocar a cada (km)", "5.000")
        save().performClick()
        assertEquals(Triple("Óleo", 5_000, null), saved)
    }

    /** Typed in miles, gallons and dollars; kept in kilometres and litres. */
    @Test
    fun imperial_isStoredInMetric() {
        Texts.language = Language.ENGLISH
        Units.system = UnitSystem.IMPERIAL
        Units.country = "US"
        var fueling: FuelingEntity? = null
        var item: Triple<String, Int?, Int?>? = null
        show {
            Column {
                FuelingDialog(210_000.0, 0.9246, {}) { fueling = it }
                ItemDialog(MaintenanceItemEntity(id = 1, name = "Freios", intervalKm = 4_828), {}, null) { name, km, months -> item = Triple(name, km, months) }
            }
        }
        compose.onNodeWithText("130488").assertExists()
        compose.onNodeWithText("3.500").assertExists()
        type("Odometer (mi)", "130,500")
        type("Gallons", "15.2")
        type("Price per gallon (\$)", "3.459")
        compose.onAllNodesWithText("Save")[0].performClick()
        assertEquals(130_500 * 1.609344, fueling!!.km, 0.001)
        assertEquals(15.2 * 3.785411784, fueling!!.litres, 1e-6)
        assertEquals("what was paid", 15.2 * 3.459, fueling!!.litres * fueling!!.pricePerL, 1e-6)

        compose.onNodeWithText("3000").assertExists()
        compose.onAllNodesWithText("Save")[1].performClick()
        assertEquals("opening and saving does not drift", Triple("Freios", 4_828, null), item)
    }

    @Test
    fun english_readsEnglishNumbersAndKeepsSuggestionsTranslatable() {
        Texts.language = Language.ENGLISH
        var fueling: FuelingEntity? = null
        var renamed: String? = null
        show {
            Column {
                FuelingDialog(214_700.4, 6.39, {}) { fueling = it }
                ItemDialog(MaintenanceItemEntity(id = 1, name = "Freios"), {}, null) { name, _, _ -> renamed = name }
            }
        }
        type("Odometer (km)", "214,700")
        type("Litres", "61.5")
        compose.onNodeWithText("6.39").assertExists()
        compose.onAllNodesWithText("Save")[0].performClick()
        assertEquals(214_700.0, fueling!!.km, 0.0)
        assertEquals(61.5, fueling!!.litres, 0.0)
        assertEquals(6.39, fueling!!.pricePerL, 0.0)

        compose.onNodeWithText("Brakes").assertExists()
        compose.onAllNodesWithText("Save")[1].performClick()
        assertEquals("the stored name keeps following the language", "Freios", renamed)
    }
}
