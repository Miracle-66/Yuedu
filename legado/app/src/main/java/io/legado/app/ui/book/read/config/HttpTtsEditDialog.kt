package io.legado.app.ui.book.read.config

import android.app.Activity.RESULT_OK
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.Toolbar
import androidx.fragment.app.viewModels
import io.legado.app.R
import io.legado.app.base.BaseDialogFragment
import io.legado.app.data.entities.HttpTTS
import io.legado.app.databinding.DialogHttpTtsEditBinding
import io.legado.app.lib.dialogs.alert
import io.legado.app.lib.theme.primaryColor
import io.legado.app.ui.about.AppLogDialog
import io.legado.app.ui.code.CodeEditActivity
import io.legado.app.ui.login.SourceLoginActivity
import io.legado.app.ui.widget.code.addJsPattern
import io.legado.app.ui.widget.code.addJsonPattern
import io.legado.app.ui.widget.code.addLegadoPattern
import io.legado.app.utils.GSON
import io.legado.app.utils.applyTint
import io.legado.app.utils.sendToClip
import io.legado.app.utils.setLayout
import io.legado.app.utils.showDialogFragment
import io.legado.app.utils.showHelp
import io.legado.app.utils.startActivity
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding

class HttpTtsEditDialog() : BaseDialogFragment(R.layout.dialog_http_tts_edit, true),
    Toolbar.OnMenuItemClickListener {

    constructor(id: Long) : this() {
        arguments = Bundle().apply {
            putLong("id", id)
        }
    }

    private val binding by viewBinding(DialogHttpTtsEditBinding::bind)
    private val viewModel by viewModels<HttpTtsEditViewModel>()
    private var focusedEditText: EditText? = null

    override fun onStart() {
        super.onStart()
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onFragmentCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolBar.setBackgroundColor(primaryColor)
        binding.tvUrl.run {
            addLegadoPattern()
            addJsonPattern()
            addJsPattern()
        }
        binding.tvLoginUrl.run {
            addLegadoPattern()
            addJsonPattern()
            addJsPattern()
        }
        binding.tvLoginUi.addJsonPattern()
        binding.tvLoginCheckJs.addJsPattern()
        binding.tvHeaders.run {
            addLegadoPattern()
            addJsonPattern()
            addJsPattern()
        }
        binding.tvJsLib.run {
            addLegadoPattern()
            addJsonPattern()
            addJsPattern()
        }
        viewModel.initData(arguments) {
            initView(httpTTS = it)
        }
        initMenu()
    }

    fun initMenu() {
        binding.toolBar.inflateMenu(R.menu.speak_engine_edit)
        binding.toolBar.menu.applyTint(requireContext())
        binding.toolBar.setOnMenuItemClickListener(this)
    }

    fun initView(httpTTS: HttpTTS) {
        binding.tvName.setText(httpTTS.name)
        binding.tvUrl.setText(httpTTS.url)
        binding.tvContentType.setText(httpTTS.contentType)
        binding.tvConcurrentRate.setText(httpTTS.concurrentRate)
        binding.tvLoginUrl.setText(httpTTS.loginUrl)
        binding.tvLoginUi.setText(httpTTS.loginUi)
        binding.tvLoginCheckJs.setText(httpTTS.loginCheckJs)
        binding.tvHeaders.setText(httpTTS.header)
        binding.tvJsLib.setText(httpTTS.jsLib)
    }


    private val textEditLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val view = focusedEditText
            if (view == null) {
                toastOnUi(R.string.focus_lost_on_textbox)
                return@registerForActivityResult
            }
            view.requestFocus()
            result.data?.getStringExtra("text")?.let {
                view.setText(it)
            }
            result.data?.getIntExtra("cursorPosition", -1)?.takeIf { it in 0 ..< view.text.length }?.let {
                view.setSelection(it)
            }
        }
    }
    private fun onFullEditClicked() {
        val view = dialog?.window?.decorView?.findFocus()
        if (view is EditText) {
            val hint = findParentTextInputLayout(view)?.hint?.toString()
            focusedEditText = view
            val currentText = view.text.toString()
            val intent = Intent(requireActivity(), CodeEditActivity::class.java).apply {
                putExtra("text", currentText)
                putExtra("title", hint)
                putExtra("cursorPosition", view.selectionStart)
            }
            textEditLauncher.launch(intent)
        } else {
            toastOnUi(R.string.please_focus_cursor_on_textbox)
        }
    }
    override fun onMenuItemClick(item: MenuItem?): Boolean {
        when (item?.itemId) {
            R.id.menu_fullscreen_edit -> onFullEditClicked()
            R.id.menu_save -> viewModel.save(dataFromView()) {
                dismissAllowingStateLoss()
                toastOnUi("保存成功")
            }
            R.id.menu_ai_tts_preset -> showAiTtsPresetDialog()
            R.id.menu_login -> dataFromView().let { httpTts ->
                if (httpTts.loginUrl.isNullOrBlank()) {
                    toastOnUi("登录url不能为空")
                } else {
                    viewModel.save(httpTts) {
                        startActivity<SourceLoginActivity> {
                            putExtra("type", "httpTts")
                            putExtra("key", httpTts.id.toString())
                        }
                    }
                }
            }
            R.id.menu_show_login_header -> alert {
                setTitle(R.string.login_header)
                dataFromView().getLoginHeader()?.let { loginHeader ->
                    setMessage(loginHeader)
                }
            }
            R.id.menu_del_login_header -> dataFromView().removeLoginHeader()
            R.id.menu_copy_source -> dataFromView().let {
                context?.sendToClip(GSON.toJson(it))
            }
            R.id.menu_paste_source -> viewModel.importFromClip {
                initView(it)
            }
            R.id.menu_log -> showDialogFragment<AppLogDialog>()
            R.id.menu_help -> showHelp("httpTTSHelp")
        }
        return true
    }

    private fun dataFromView(): HttpTTS {
        return HttpTTS(
            id = viewModel.id ?: System.currentTimeMillis(),
            name = binding.tvName.text.toString(),
            url = binding.tvUrl.text.toString(),
            contentType = binding.tvContentType.text?.toString(),
            concurrentRate = binding.tvConcurrentRate.text?.toString(),
            loginUrl = binding.tvLoginUrl.text?.toString(),
            loginUi = binding.tvLoginUi.text?.toString(),
            loginCheckJs = binding.tvLoginCheckJs.text?.toString(),
            header = binding.tvHeaders.text?.toString(),
            jsLib = binding.tvJsLib.text?.toString()
        )
    }

    private fun showAiTtsPresetDialog() {
        val items = listOf<CharSequence>(
            getString(R.string.openai_tts),
            getString(R.string.openai_tts_hd),
            getString(R.string.azure_tts),
            getString(R.string.import_from_json)
        )
        alert {
            setTitle(R.string.select_ai_tts_preset)
            items(items) { _, which ->
                when (which) {
                    0 -> showApiKeyInputAndGenerateJson("openai")
                    1 -> showApiKeyInputAndGenerateJson("openai-hd")
                    2 -> showApiKeyInputAndGenerateJson("azure")
                    3 -> showImportJsonDialog()
                }
            }
        }
    }

    private fun showApiKeyInputAndGenerateJson(type: String) {
        val editText = EditText(requireContext()).apply {
            hint = getString(R.string.enter_api_key)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(64, 32, 64, 32)
        }
        alert {
            setTitle(R.string.enter_api_key)
            setCustomView(editText)
            okButton {
                val apiKey = editText.text.toString().trim()
                if (apiKey.isBlank()) {
                    toastOnUi(R.string.enter_api_key)
                    return@okButton
                }
                val json = generateTtsJson(type, apiKey)
                copyToClipboardAndShowTip(json)
            }
            cancelButton()
        }
    }

    private fun generateTtsJson(type: String, apiKey: String): String {
        return when (type) {
            "openai" -> buildOpenAiTtsJson("tts-1", apiKey)
            "openai-hd" -> buildOpenAiTtsJson("tts-1-hd", apiKey)
            "azure" -> buildAzureTtsJson(apiKey)
            else -> ""
        }
    }

    private fun buildOpenAiTtsJson(model: String, apiKey: String): String {
        // 构建 body 字符串（不含外层引号）
        val bodyStr = """{"model":"$model","input":"{{speakText}}","voice":"alloy","speed":1.0}"""
        // 转义 body 中的双引号用于嵌入 JSON
        val bodyEscaped = bodyStr.replace("\"", "\\\"")
        // 构建 URL（包含 method 和 body）
        val url = "https://api.openai.com/v1/audio/speech,{\"method\":\"POST\",\"body\":\"$bodyEscaped\"}"
        // 构建完整的 HttpTTS JSON
        return """
{
  "name": "OpenAI TTS ${model}",
  "url": "${escapeJsonString(url)}",
  "contentType": "audio/mpeg",
  "header": "Authorization: Bearer $apiKey",
  "concurrentRate": "0"
}
        """.trimIndent()
    }

    private fun buildAzureTtsJson(apiKey: String): String {
        // Azure TTS SSML body
        val bodyStr = """<speak version='1.0' xml:lang='zh-CN'><voice name='zh-CN-XiaoxiaoNeural'>{{speakText}}</voice></speak>"""
        val bodyEscaped = bodyStr.replace("\"", "\\\"")
        val url = "https://eastus.tts.speech.microsoft.com/cognitiveservices/v1,{\"method\":\"POST\",\"body\":\"$bodyEscaped\"}"
        return """
{
  "name": "Azure TTS",
  "url": "${escapeJsonString(url)}",
  "contentType": "audio/mpeg",
  "header": "Ocp-Apim-Subscription-Key: $apiKey",
  "concurrentRate": "0"
}
        """.trimIndent()
    }

    private fun escapeJsonString(str: String): String {
        return str.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }

    private fun showImportJsonDialog() {
        val editText = EditText(requireContext()).apply {
            hint = getString(R.string.paste_json_here)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 5
            setPadding(64, 32, 64, 32)
        }
        alert {
            setTitle(R.string.import_from_json)
            setCustomView(editText)
            okButton {
                val json = editText.text.toString().trim()
                if (json.isBlank()) {
                    toastOnUi(R.string.json_empty)
                    return@okButton
                }
                importHttpTtsFromJson(json)
            }
            cancelButton()
        }
    }

    private fun importHttpTtsFromJson(json: String) {
        HttpTTS.fromJson(json).onSuccess { httpTts ->
            initView(httpTts)
            toastOnUi(R.string.import_success)
        }.onFailure {
            toastOnUi("${getString(R.string.import_failed)}: ${it.message}")
        }
    }

    private fun copyToClipboardAndShowTip(json: String) {
        context?.sendToClip(json)
        alert {
            setTitle(R.string.json_copied)
            setMessage(getString(R.string.json_copied_tip))
            okButton()
        }
    }

    private fun isSame(): Boolean{
        val httpTTS = viewModel.httpTTS ?: return binding.tvName.text.toString().isEmpty()
        return dataFromView().equal(httpTTS)
    }

    override fun dismiss() {
        if (!isSame()) {
            alert(R.string.exit) {
                setMessage(R.string.exit_no_save)
                positiveButton(R.string.yes)
                negativeButton(R.string.no) {
                    super.dismiss()
                }
            }
        } else {
            super.dismiss()
        }
    }

}