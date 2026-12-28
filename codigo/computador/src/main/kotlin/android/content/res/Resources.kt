package android.content.res

import com.example.agenticcar.R
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts

/** Os textos do app, tirados do strings.xml dele ao compilar. */
class Resources {
    fun getString(id: Int, vararg args: Any): String = 
        (if (Texts.language == Language.ENGLISH) R.ingles else R.portugues)[id].let { if (args.isEmpty()) it else it.format(Texts.locale, *args) }
}
