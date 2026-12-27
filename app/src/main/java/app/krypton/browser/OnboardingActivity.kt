package app.krypton.browser

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.RadioGroup

class OnboardingActivity : LocalizedActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)
        val next = findViewById<Button>(R.id.next)
        findViewById<CheckBox>(R.id.consent).setOnCheckedChangeListener { _, checked ->
            next.isEnabled = checked
        }
        next.setOnClickListener {
            val engines = findViewById<RadioGroup>(R.id.engines)
            Settings(this).apply {
                searchEngine = if (engines.checkedRadioButtonId == R.id.duckduckgo) {
                    SearchEngine.DUCKDUCKGO
                } else {
                    SearchEngine.BRAVE
                }
                onboarded = true
            }
            startActivity(Intent(this, MainActivity::class.java).setData(intent.data))
            finish()
        }
        findViewById<View>(R.id.content).apply {
            alpha = 0f
            animate().alpha(1f).setDuration(200).start()
        }
    }
}
