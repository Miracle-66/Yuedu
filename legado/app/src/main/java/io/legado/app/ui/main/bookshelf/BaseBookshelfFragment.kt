package io.legado.app.ui.main.bookshelf

import android.annotation.SuppressLint
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.core.view.indices
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.LiveData
import io.legado.app.R
import io.legado.app.base.VMBaseFragment
import io.legado.app.constant.EventBus
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookGroup
import io.legado.app.databinding.DialogBookshelfConfigBinding
import io.legado.app.databinding.DialogEditTextBinding
import io.legado.app.help.DirectLinkUpload
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.dialogs.alert
import io.legado.app.model.ReadBook
import io.legado.app.ui.about.AppLogDialog
import io.legado.app.ui.book.cache.CacheActivity
import io.legado.app.ui.book.group.GroupManageDialog
import io.legado.app.ui.book.import.local.ImportBookActivity
import io.legado.app.ui.book.import.remote.RemoteBookActivity
import io.legado.app.ui.book.manage.BookshelfManageActivity
import io.legado.app.ui.book.search.SearchActivity
import io.legado.app.ui.file.HandleFileContract
import io.legado.app.ui.main.MainFragmentInterface
import io.legado.app.ui.main.MainViewModel
import io.legado.app.ui.widget.dialog.WaitDialog
import io.legado.app.utils.checkByIndex
import io.legado.app.utils.getCheckedIndex
import io.legado.app.utils.isAbsUrl
import io.legado.app.utils.postEvent
import io.legado.app.utils.readText
import io.legado.app.utils.sendToClip
import io.legado.app.utils.showDialogFragment
import io.legado.app.utils.startActivity
import io.legado.app.utils.toastOnUi
import java.util.Locale

abstract class BaseBookshelfFragment(layoutId: Int) : VMBaseFragment<BookshelfViewModel>(layoutId),
    MainFragmentInterface {

    override val position: Int? get() = arguments?.getInt("position")

    val activityViewModel by activityViewModels<MainViewModel>()
    override val viewModel by viewModels<BookshelfViewModel>()

    private val importBookshelf = registerForActivityResult(HandleFileContract()) {
        kotlin.runCatching {
            it.uri?.readText(requireContext())?.let { text ->
                viewModel.importBookshelf(text, groupId)
            }
        }.onFailure {
            toastOnUi(it.localizedMessage ?: "ERROR")
        }
    }
    private val exportResult = registerForActivityResult(HandleFileContract()) {
        it.uri?.let { uri ->
            alert(R.string.export_success) {
                if (uri.toString().isAbsUrl()) {
                    setMessage(DirectLinkUpload.getSummary())
                }
                val alertBinding = DialogEditTextBinding.inflate(layoutInflater).apply {
                    editView.hint = getString(R.string.path)
                    editView.setText(uri.toString())
                }
                customView { alertBinding.root }
                okButton {
                    requireContext().sendToClip(uri.toString())
                }
            }
        }
    }
    abstract val groupId: Long
    abstract val books: List<Book>
    abstract var onlyUpdateRead: Boolean
    private var groupsLiveData: LiveData<List<BookGroup>>? = null
    private val waitDialog by lazy {
        WaitDialog(requireContext()).apply {
            setOnCancelListener {
                viewModel.addBookJob?.cancel()
            }
        }
    }

    abstract fun gotoTop()

    override fun onCompatCreateOptionsMenu(menu: Menu) {
        menuInflater.inflate(R.menu.main_bookshelf, menu)
    }

    override fun onCompatOptionsItemSelected(item: MenuItem) {
        super.onCompatOptionsItemSelected(item)
        when (item.itemId) {
            R.id.menu_remote -> startActivity<RemoteBookActivity>()
            R.id.menu_search -> startActivity<SearchActivity>()
            R.id.menu_update_toc -> activityViewModel.upToc(books, onlyUpdateRead)
            R.id.menu_bookshelf_layout -> configBookshelf()
            R.id.menu_group_manage -> showDialogFragment<GroupManageDialog>()
            R.id.menu_add_local -> startActivity<ImportBookActivity>()
            R.id.menu_add_url -> showAddBookByUrlAlert()
            R.id.menu_bookshelf_manage -> startActivity<BookshelfManageActivity> {
                putExtra("groupId", groupId)
            }

            R.id.menu_download -> startActivity<CacheActivity> {
                putExtra("groupId", groupId)
            }

            R.id.menu_export_bookshelf -> viewModel.exportBookshelf(books) { file ->
                exportResult.launch {
                    mode = HandleFileContract.EXPORT
                    fileData =
                        HandleFileContract.FileData("bookshelf.json", file, "application/json")
                }
            }

            R.id.menu_import_bookshelf -> importBookshelfAlert(groupId)
            R.id.menu_log -> showDialogFragment<AppLogDialog>()
            R.id.menu_txt_sync -> syncTxtCloudProgress()
            R.id.menu_txt_sync_check -> checkTxtCloudProgress()
        }
    }

    protected fun initBookGroupData() {
        groupsLiveData?.removeObservers(viewLifecycleOwner)
        groupsLiveData = appDb.bookGroupDao.show.apply {
            observe(viewLifecycleOwner) {
                upGroup(it)
            }
        }
    }

    abstract fun upGroup(data: List<BookGroup>)

    abstract fun upSort()

    override fun observeLiveBus() {
        viewModel.addBookProgressLiveData.observe(this) { count ->
            if (count < 0) {
                waitDialog.dismiss()
            } else {
                waitDialog.setText("添加中... ($count)")
            }
        }
    }

    @SuppressLint("InflateParams")
    fun showAddBookByUrlAlert() {
        alert(titleResource = R.string.add_book_url) {
            val alertBinding = DialogEditTextBinding.inflate(layoutInflater).apply {
                editView.hint = "url"
            }
            customView { alertBinding.root }
            okButton {
                alertBinding.editView.text?.toString()?.let {
                    waitDialog.setText("添加中...")
                    waitDialog.show()
                    viewModel.addBookByUrl(it)
                }
            }
            cancelButton()
        }
    }

    @SuppressLint("InflateParams")
    fun configBookshelf() {
        alert(titleResource = R.string.bookshelf_layout) {
            var bookshelfLayout = AppConfig.bookshelfLayout
            var bookshelfSort = AppConfig.bookshelfSort
            var showBookname = AppConfig.showBookname
            val alertBinding =
                DialogBookshelfConfigBinding.inflate(layoutInflater)
                    .apply {
                        if (AppConfig.bookGroupStyle !in 0..<spGroupStyle.count) {
                            AppConfig.bookGroupStyle = 0
                        }
                        if (bookshelfLayout !in rgLayout.indices) {
                            bookshelfLayout = 0
                            AppConfig.bookshelfLayout = 0
                        }
                        if (bookshelfSort !in rgSort.indices) {
                            bookshelfSort = 0
                            AppConfig.bookshelfSort = 0
                        }
                        if (showBookname !in rgbLayout.indices) {
                            showBookname = 0
                            AppConfig.showBookname = 0
                        }
                        spGroupStyle.setSelection(AppConfig.bookGroupStyle)
                        swShowUnread.isChecked = AppConfig.showUnread
                        swShowLastUpdateTime.isChecked = AppConfig.showLastUpdateTime
                        swShowWaitUpBooks.isChecked = AppConfig.showWaitUpCount
                        swShowBookshelfFastScroller.isChecked = AppConfig.showBookshelfFastScroller
                        rgLayout.checkByIndex(bookshelfLayout)
                        rgbLayout.checkByIndex(showBookname)
                        if (bookshelfLayout < 2) {
                            bookNameChoice.visibility = View.GONE
                        }
                        rgLayout.setOnCheckedChangeListener { group, checkedId ->
                            val index = group.getCheckedIndex()
                            bookNameChoice.visibility = if (index > 1) View.VISIBLE else View.GONE
                        }
                        rgSort.checkByIndex(bookshelfSort)
                        margin.progress = AppConfig.bookshelfMargin
                    }
            customView { alertBinding.root }
            okButton {
                alertBinding.apply {
                    var notifyMain = false
                    var recreate = false
                    if (AppConfig.bookGroupStyle != spGroupStyle.selectedItemPosition) {
                        AppConfig.bookGroupStyle = spGroupStyle.selectedItemPosition
                        notifyMain = true
                    }
                    if (showBookname != rgbLayout.getCheckedIndex()) {
                        AppConfig.showBookname = rgbLayout.getCheckedIndex()
                        recreate = true
                    }
                    if (AppConfig.bookshelfMargin != margin.progress) {
                        AppConfig.bookshelfMargin = margin.progress
                        recreate = true
                    }
                    if (AppConfig.showUnread != swShowUnread.isChecked) {
                        AppConfig.showUnread = swShowUnread.isChecked
                        postEvent(EventBus.BOOKSHELF_REFRESH, "")
                    }
                    if (AppConfig.showLastUpdateTime != swShowLastUpdateTime.isChecked) {
                        AppConfig.showLastUpdateTime = swShowLastUpdateTime.isChecked
                        postEvent(EventBus.BOOKSHELF_REFRESH, "")
                    }
                    if (AppConfig.showWaitUpCount != swShowWaitUpBooks.isChecked) {
                        AppConfig.showWaitUpCount = swShowWaitUpBooks.isChecked
                        activityViewModel.postUpBooksLiveData(true)
                    }
                    if (AppConfig.showBookshelfFastScroller != swShowBookshelfFastScroller.isChecked) {
                        AppConfig.showBookshelfFastScroller = swShowBookshelfFastScroller.isChecked
                        postEvent(EventBus.BOOKSHELF_REFRESH, "")
                    }
                    if (bookshelfSort != rgSort.getCheckedIndex()) {
                        AppConfig.bookshelfSort = rgSort.getCheckedIndex()
                        upSort()
                    }
                    if (bookshelfLayout != rgLayout.getCheckedIndex()) {
                        AppConfig.bookshelfLayout = rgLayout.getCheckedIndex()
                        if (AppConfig.bookshelfLayout < 2) {
                            activityViewModel.booksGridRecycledViewPool.clear()
                        } else {
                            activityViewModel.booksListRecycledViewPool.clear()
                        }
                        recreate = true
                    }
                    if (recreate) {
                        postEvent(EventBus.RECREATE, "")
                    } else if (notifyMain) {
                        postEvent(EventBus.NOTIFY_MAIN, false)
                    }
                }
            }
            cancelButton()
        }
    }


    private fun importBookshelfAlert(groupId: Long) {
        alert(titleResource = R.string.import_bookshelf) {
            val alertBinding = DialogEditTextBinding.inflate(layoutInflater).apply {
                editView.hint = "url/json"
            }
            customView { alertBinding.root }
            okButton {
                alertBinding.editView.text?.toString()?.let {
                    viewModel.importBookshelf(it, groupId)
                }
            }
            cancelButton()
            neutralButton(R.string.select_file) {
                importBookshelf.launch {
                    mode = HandleFileContract.FILE
                    allowExtensions = arrayOf("txt", "json")
                }
            }
        }
    }

    fun syncTxtProgressOnRefresh() {
        ReadBook.syncAllTxtBooksAsync("check") { report ->
            if (!isAdded) return@syncAllTxtBooksAsync
            if (report.error == "not_configured" || report.error == "disabled") {
                return@syncAllTxtBooksAsync
            }
            if (report.applied > 0 || report.uploaded > 0 || report.conflicts > 0 ||
                report.failed > 0 || report.authFailed
            ) {
                toastOnUi(buildTxtSyncMessage(report))
            }
        }
    }

    private fun syncTxtCloudProgress() {
        toastOnUi(R.string.txt_sync_syncing)
        ReadBook.syncAllTxtBooksAsync("sync") { report ->
            if (isAdded) {
                toastOnUi(buildTxtSyncMessage(report))
            }
        }
    }

    private fun checkTxtCloudProgress() {
        toastOnUi(R.string.txt_sync_checking)
        ReadBook.syncAllTxtBooksAsync("check") { report ->
            if (isAdded) {
                showTxtSyncReport(report)
            }
        }
    }

    private fun applyCloudTxtDiffs() {
        ReadBook.syncAllTxtBooksAsync("apply_remote") { report ->
            if (isAdded) {
                val message = StringBuilder(getString(R.string.txt_sync_applied_count, report.applied))
                if (report.failed > 0) {
                    message.append("\n")
                        .append(getString(R.string.txt_sync_sync_failed, report.failed))
                }
                toastOnUi(message.toString())
            }
        }
    }

    private fun showTxtSyncReport(report: ReadBook.TxtSyncReport) {
        if (report.error == "not_configured") {
            toastOnUi(R.string.txt_sync_not_configured)
            return
        }
        if (report.authFailed) {
            toastOnUi(R.string.txt_sync_pull_auth)
            return
        }
        if (report.checked == 0) {
            toastOnUi(R.string.txt_sync_no_books)
            return
        }
        val message = StringBuilder()
        val diffs = report.diffs
        if (diffs.isEmpty()) {
            message.append(getString(R.string.txt_sync_check_all_same, report.checked))
            if (report.failed > 0) {
                message.append("\n")
                    .append(getString(R.string.txt_sync_check_failed, report.failed))
            }
            alert(R.string.txt_sync_check_title) {
                setMessage(message.toString())
                okButton()
            }
            return
        }
        message.append(getString(R.string.txt_sync_check_summary, report.checked, diffs.size))
        for (diff in diffs) {
            val local = formatTxtPercent(diff.localOffset, diff.totalLength)
            val remote = diff.remoteOffset
            if (remote == null) {
                message.append("\n").append(
                    getString(R.string.txt_sync_check_line_local_only, diff.bookName, local)
                )
            } else {
                val remoteText = formatTxtPercent(remote, diff.totalLength)
                val line = if (diff.kind == "conflict") {
                    getString(
                        R.string.txt_sync_check_line_conflict,
                        diff.bookName, local, remoteText
                    )
                } else {
                    getString(R.string.txt_sync_check_line, diff.bookName, local, remoteText)
                }
                message.append("\n").append(line)
            }
        }
        if (report.failed > 0) {
            message.append("\n").append(getString(R.string.txt_sync_check_failed, report.failed))
        }
        alert(R.string.txt_sync_check_title) {
            setMessage(message.toString())
            if (diffs.any { it.remoteOffset != null }) {
                positiveButton(R.string.txt_sync_use_cloud_all) { applyCloudTxtDiffs() }
                negativeButton(R.string.close) {}
            } else {
                positiveButton(R.string.close) {}
            }
        }
    }

    private fun buildTxtSyncMessage(report: ReadBook.TxtSyncReport): String {
        if (report.error == "not_configured") return getString(R.string.txt_sync_not_configured)
        if (report.authFailed) return getString(R.string.txt_sync_pull_auth)
        if (report.checked == 0) return getString(R.string.txt_sync_no_books)
        val parts = mutableListOf<String>()
        if (report.applied > 0 || report.uploaded > 0) {
            parts.add(
                getString(R.string.txt_sync_sync_result, report.applied, report.uploaded)
            )
        } else if (report.conflicts == 0 && report.failed == 0) {
            parts.add(getString(R.string.txt_sync_pull_latest))
        }
        if (report.conflicts > 0) {
            parts.add(getString(R.string.txt_sync_sync_conflicts, report.conflicts))
        }
        if (report.failed > 0) {
            parts.add(getString(R.string.txt_sync_sync_failed, report.failed))
        }
        if (parts.isEmpty()) parts.add(getString(R.string.txt_sync_pull_latest))
        return parts.joinToString("\n")
    }

    private fun formatTxtPercent(offset: Int, total: Int): String {
        val pct = if (total > 0) offset.coerceIn(0, total) * 100.0 / total else 0.0
        return String.format(Locale.getDefault(), "%.1f%%", pct)
    }

}