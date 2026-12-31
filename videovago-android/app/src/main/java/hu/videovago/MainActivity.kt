package hu.videovago

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Toast

/** Start screen: pick a video (or receive one via Share), then choose the editing mode. */
class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.tileOpen).setOnClickListener { pickVideo() }
        findViewById<View>(R.id.tileJoin).setOnClickListener { pickVideos() }
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND_MULTIPLE) {
            @Suppress("DEPRECATION")
            val list = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
            if (!list.isNullOrEmpty()) openJoin(list)
            return
        }
        val u: Uri? = when (intent?.action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            }
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (u != null) chooseMode(u)
    }

    private fun pickVideo() {
        @Suppress("DEPRECATION")
        startActivityForResult(videoPicker(this, multiple = false), REQ_OPEN)
    }

    private fun pickVideos() {
        Toast.makeText(this, "Hosszan nyomva több videót is kijelölhetsz. A ☰ menüből a Galéria is megnyitható.", Toast.LENGTH_LONG).show()
        @Suppress("DEPRECATION")
        startActivityForResult(videoPicker(this, multiple = true), REQ_JOIN)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_OPEN && resultCode == RESULT_OK) {
            val u = data?.data ?: return
            runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            chooseMode(u)
        }
        if (requestCode == REQ_JOIN && resultCode == RESULT_OK && data != null) {
            val list = pickedVideos(this, data)
            if (list.isNotEmpty()) openJoin(list)
        }
    }

    private fun openJoin(list: List<Uri>) {
        startActivity(
            Intent(this, EditorActivity::class.java)
                .putStringArrayListExtra(EditorActivity.EXTRA_JOIN, ArrayList(list.map { it.toString() })),
        )
    }

    private fun chooseMode(u: Uri) {
        val view = layoutInflater.inflate(R.layout.dialog_mode, null)
        view.findViewById<ModeDiagramView>(R.id.diagMulti).multi = true
        val dlg = AlertDialog.Builder(this).setView(view).create()
        view.findViewById<View>(R.id.cardTrim).setOnClickListener { dlg.dismiss(); openEditor(u, multi = false) }
        view.findViewById<View>(R.id.cardMulti).setOnClickListener { dlg.dismiss(); openEditor(u, multi = true) }
        view.findViewById<View>(R.id.btnModeCancel).setOnClickListener { dlg.dismiss() }
        dlg.show()
    }

    private fun openEditor(u: Uri, multi: Boolean) {
        val i = Intent(this, EditorActivity::class.java)
            .setDataAndType(u, "video/*")
            .putExtra(EditorActivity.EXTRA_MULTI, multi)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(i)
    }

    companion object {
        private const val REQ_OPEN = 1
        private const val REQ_JOIN = 2

        /**
         * The system file picker, with the installed gallery apps listed in its side menu.
         * That list only appears for GET_CONTENT; and since newer Android versions answer
         * GET_CONTENT for videos with the photo picker, which has no such menu, the file
         * picker is addressed by its package.
         */
        fun videoPicker(ctx: Context, multiple: Boolean): Intent {
            val open = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*")
            val files = ctx.packageManager.resolveActivity(open, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            val get = Intent(Intent.ACTION_GET_CONTENT).setType("video/*").setPackage(files)
            val i = if (files != null && get.resolveActivity(ctx.packageManager) != null) get else open
            return i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        }

        /** Videos chosen in the picker or a gallery app, one or more. */
        fun pickedVideos(ctx: Context, data: Intent): List<Uri> {
            val clip = data.clipData
            val list = if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } else listOfNotNull(data.data)
            for (u in list) {
                runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            return list
        }
    }
}
