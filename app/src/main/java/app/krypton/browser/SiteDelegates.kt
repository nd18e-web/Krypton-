package app.krypton.browser

import android.Manifest
import android.content.pm.PackageManager
import android.webkit.MimeTypeMap
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.InputType
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.IsoFields
import java.util.Locale
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import android.net.Uri
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AlertPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.FilePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSession.PromptDelegate.TextPrompt

class SitePermissions(private val activity: LocalizedActivity) : PermissionDelegate {

    private var pending: PermissionDelegate.Callback? = null

    private val request = activity.registerForActivityResult(RequestMultiplePermissions()) { granted ->
        val ok = granted.values.any { it } &&
            granted.all { (name, yes) -> yes || name == Manifest.permission.ACCESS_FINE_LOCATION }
        if (ok) pending?.grant() else pending?.reject()
        pending = null
    }

    override fun onAndroidPermissionsRequest(
        session: GeckoSession,
        permissions: Array<out String>?,
        callback: PermissionDelegate.Callback
    ) {
        val settings = Settings(activity)
        val wanted = permissions.orEmpty().toList()
        val enabled = wanted.all {
            when (it) {
                Manifest.permission.CAMERA -> settings.camera
                Manifest.permission.RECORD_AUDIO -> settings.microphone
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION -> settings.location
                else -> true
            }
        }
        if (!enabled) {
            callback.reject()
            return
        }
        pending?.reject()
        pending = callback
        request.launch(wanted.toTypedArray())
    }

    override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int> {
        if (perm.permission == PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE) {
            return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW)
        }
        if (perm.permission != PermissionDelegate.PERMISSION_GEOLOCATION || !Settings(activity).location) {
            return GeckoResult.fromValue(ContentPermission.VALUE_DENY)
        }
        val result = GeckoResult<Int>()
        ask(activity.localized().getString(R.string.allow_location), perm.uri) {
            result.complete(if (it) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
        }
        return result
    }

    override fun onMediaPermissionRequest(
        session: GeckoSession,
        uri: String,
        video: Array<out PermissionDelegate.MediaSource>?,
        audio: Array<out PermissionDelegate.MediaSource>?,
        callback: PermissionDelegate.MediaCallback
    ) {
        val settings = Settings(activity)
        val camera = video?.firstOrNull().takeIf { settings.camera && allowed(Manifest.permission.CAMERA) }
        val microphone = audio?.firstOrNull()
            .takeIf { settings.microphone && allowed(Manifest.permission.RECORD_AUDIO) }
        if ((video != null && camera == null) || (audio != null && microphone == null)) {
            callback.reject()
            return
        }
        val strings = activity.localized()
        val title = listOfNotNull(
            strings.getString(R.string.allow_camera).takeIf { video != null },
            strings.getString(R.string.allow_microphone).takeIf { audio != null }
        ).joinToString(" + ")
        ask(title, uri) {
            if (it) callback.grant(camera, microphone) else callback.reject()
        }
    }

    private fun allowed(permission: String) =
        activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun ask(title: String, uri: String, answer: (Boolean) -> Unit) {
        if (activity.isFinishing) {
            answer(false)
            return
        }
        var allowed = false
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setMessage(Uri.parse(uri).host)
            .setPositiveButton(android.R.string.ok) { _, _ -> allowed = true }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { answer(allowed) }
            .show()
            .also(activity::guard)
    }
}

class Prompts(private val activity: LocalizedActivity) : PromptDelegate {

    private var filePrompt: FilePrompt? = null
    private var fileResult: GeckoResult<PromptResponse>? = null

    private val single = activity.registerForActivityResult(OpenDocument()) { finishFile(listOfNotNull(it)) }
    private val multiple = activity.registerForActivityResult(OpenMultipleDocuments()) { finishFile(it) }

    override fun onAlertPrompt(session: GeckoSession, prompt: AlertPrompt) = show(prompt) {
        setTitle(site(prompt.title))
        setMessage(prompt.message)
        setPositiveButton(android.R.string.ok, null)
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt) = show(prompt) { respond ->
        setTitle(site(prompt.title))
        setMessage(prompt.message)
        setPositiveButton(android.R.string.ok) { _, _ ->
            respond { prompt.confirm(ButtonPrompt.Type.POSITIVE) }
        }
        setNegativeButton(android.R.string.cancel) { _, _ ->
            respond { prompt.confirm(ButtonPrompt.Type.NEGATIVE) }
        }
    }

    override fun onTextPrompt(session: GeckoSession, prompt: TextPrompt) = show(prompt) { respond ->
        val input = EditText(activity)
        input.setText(prompt.defaultValue)
        setTitle(site(prompt.title))
        setMessage(prompt.message)
        setView(input)
        setPositiveButton(android.R.string.ok) { _, _ -> respond { prompt.confirm(input.text.toString()) } }
        setNegativeButton(android.R.string.cancel, null)
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt) = show(prompt) { respond ->
        val items = prompt.choices
            .flatMap { it.items?.toList() ?: listOf(it) }
            .filterNot { it.disabled || it.separator }
        val labels = items.map<ChoicePrompt.Choice, CharSequence> { it.label }.toTypedArray()
        if (prompt.type == ChoicePrompt.Type.MULTIPLE) {
            val checked = items.map { it.selected }.toBooleanArray()
            setMultiChoiceItems(labels, checked) { _, index, value -> checked[index] = value }
            setPositiveButton(android.R.string.ok) { _, _ ->
                respond { prompt.confirm(items.filterIndexed { index, _ -> checked[index] }.toTypedArray()) }
            }
        } else {
            setItems(labels) { _, index -> respond { prompt.confirm(items[index]) } }
        }
    }

    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt) = show(prompt) { respond ->
        val options = prompt.authOptions
        val onlyPassword = options.flags and AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
        val user = EditText(activity)
        user.setText(options.username)
        val password = EditText(activity)
        password.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val form = LinearLayout(activity)
        form.orientation = LinearLayout.VERTICAL
        if (!onlyPassword) form.addView(user)
        form.addView(password)
        setTitle(prompt.title)
        setMessage(prompt.message)
        setView(form)
        setPositiveButton(android.R.string.ok) { _, _ ->
            respond {
                if (onlyPassword) prompt.confirm(password.text.toString())
                else prompt.confirm(user.text.toString(), password.text.toString())
            }
        }
        setNegativeButton(android.R.string.cancel, null)
    }

    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt): GeckoResult<PromptResponse> {
        if (activity.isFinishing) return GeckoResult.fromValue(prompt.dismiss())
        val result = GeckoResult<PromptResponse>()
        val now = LocalDateTime.now()
        fun finish(value: String?) {
            result.complete(if (value == null) prompt.dismiss() else prompt.confirm(value))
        }
        fun pickTime(prefix: String) {
            var value: String? = null
            val dialog = TimePickerDialog(activity, { _, hour, minute ->
                value = prefix + String.format(Locale.ROOT, "%02d:%02d", hour, minute)
            }, now.hour, now.minute, true)
            dialog.setOnDismissListener { finish(value) }
            dialog.show()
            activity.guard(dialog)
        }
        if (prompt.type == DateTimePrompt.Type.TIME) {
            pickTime("")
            return result
        }
        var picked: LocalDate? = null
        val dialog = DatePickerDialog(activity, { _, year, month, day ->
            picked = LocalDate.of(year, month + 1, day)
        }, now.year, now.monthValue - 1, now.dayOfMonth)
        dialog.setOnDismissListener {
            val date = picked
            when {
                date == null -> finish(null)
                prompt.type == DateTimePrompt.Type.DATETIME_LOCAL -> pickTime("${date}T")
                prompt.type == DateTimePrompt.Type.MONTH -> finish(date.toString().substring(0, 7))
                prompt.type == DateTimePrompt.Type.WEEK -> finish(
                    String.format(
                        Locale.ROOT, "%04d-W%02d",
                        date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
                    )
                )
                else -> finish(date.toString())
            }
        }
        dialog.show()
        activity.guard(dialog)
        return result
    }

    override fun onFilePrompt(session: GeckoSession, prompt: FilePrompt): GeckoResult<PromptResponse> {
        finishFile(emptyList())
        val result = GeckoResult<PromptResponse>()
        filePrompt = prompt
        fileResult = result
        val accepted = prompt.mimeTypes.orEmpty().map {
            if ('/' in it) it
            else MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.removePrefix(".").lowercase())
        }
        val types = if (accepted.isEmpty() || null in accepted) arrayOf("*/*")
        else accepted.filterNotNull().toTypedArray()
        if (prompt.type == FilePrompt.Type.MULTIPLE) multiple.launch(types) else single.launch(types)
        return result
    }

    private fun finishFile(uris: List<Uri>) {
        val prompt = filePrompt ?: return
        filePrompt = null
        fileResult?.complete(
            when {
                uris.isEmpty() -> prompt.dismiss()
                prompt.type == FilePrompt.Type.MULTIPLE -> prompt.confirm(activity, uris.toTypedArray())
                else -> prompt.confirm(activity, uris[0])
            }
        )
    }

    private fun site(title: String?): String? {
        val url = originIn(title)?.toHttpUrlOrNull() ?: return title
        return url.topPrivateDomain() ?: url.host
    }

    private fun show(
        prompt: BasePrompt,
        build: AlertDialog.Builder.((() -> PromptResponse) -> Unit) -> Unit
    ): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        var done = false
        val respond: (() -> PromptResponse) -> Unit = { answer ->
            if (!done) {
                done = true
                result.complete(answer())
            }
        }
        if (activity.isFinishing) {
            respond { prompt.dismiss() }
            return result
        }
        AlertDialog.Builder(activity)
            .apply { build(respond) }
            .setOnDismissListener { respond { prompt.dismiss() } }
            .show()
            .also(activity::guard)
        return result
    }
}
