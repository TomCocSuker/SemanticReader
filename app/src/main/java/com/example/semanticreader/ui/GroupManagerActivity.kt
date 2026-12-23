package com.example.semanticreader.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatEditText
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.semanticreader.R
import com.example.semanticreader.databinding.ActivityGroupManagerBinding
import com.example.semanticreader.model.DocGroup
import com.example.semanticreader.model.DocGroup_
import com.example.semanticreader.model.Document_
import com.example.semanticreader.service.ObjectBox
import com.example.semanticreader.util.AppSettings
import io.objectbox.Box

/**
 * Manages folders: rename, delete (docs stay), reorder, change emoji icon.
 */
class GroupManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGroupManagerBinding
    private lateinit var groupBox: Box<DocGroup>
    private lateinit var adapter: GroupManageAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        AppSettings.applySavedLanguage(this)
        AppSettings.applySavedTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityGroupManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ObjectBox.init(this)
        groupBox = ObjectBox.store.boxFor(DocGroup::class.java)

        // setSupportActionBar not needed; toolbar handles navigation click directly
        binding.toolbar.setNavigationOnClickListener { finish() }

        setupRecycler()
    }

    private fun setupRecycler() {
        val groups = groupBox.query()
            .order(DocGroup_.sortOrder)
            .build()
            .find()
            .toMutableList()

        adapter = GroupManageAdapter(
            groups = groups,
            onRename = { group -> showRenameDialog(group) },
            onDelete = { group -> confirmDelete(group) },
            onIconClick = { group, iconView -> showEmojiPicker(group, iconView) },
            onOrderChanged = { ordered -> persistOrder(ordered) }
        )

        val touchHelper = ItemTouchHelper(GroupDragCallback(adapter))
        adapter.itemTouchHelper = touchHelper

        binding.groupsRecycler.layoutManager = LinearLayoutManager(this)
        binding.groupsRecycler.adapter = adapter
        touchHelper.attachToRecyclerView(binding.groupsRecycler)
    }

    // ── Emoji picker ─────────────────────────────────────────────────────────

    private fun showEmojiPicker(group: DocGroup, iconView: TextView) {
        val dialog = EmojiPickerDialog().apply {
            onEmojiSelected = { emoji ->
                group.icon = emoji
                groupBox.put(group)
                iconView.text = emoji         // instant feedback in the row
                adapter.notifyIconChanged(group.id)
            }
        }
        dialog.show(supportFragmentManager, "emoji_picker")
    }

    // ── Rename ───────────────────────────────────────────────────────────────

    private fun showRenameDialog(group: DocGroup) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_group_rename, null)
        val input = dialogView.findViewById<AppCompatEditText>(R.id.group_name_input).apply {
            setText(group.name)
            setSelection(group.name.length)
            highlightColor = AppSettings.resolveThemeColor(this@GroupManagerActivity, R.attr.colorGlassStrokeSoft)
        }

        val dialog = createMatteDialog(dialogView)

        fun saveAndClose() {
            val newName = input.text?.toString()?.trim().orEmpty()
            if (newName.isNotEmpty()) {
                group.name = newName
                groupBox.put(group)
                adapter.notifyDataSetChanged()
                dialog.dismiss()
            }
        }

        input.setOnEditorActionListener { _, _, _ ->
            saveAndClose()
            true
        }
        dialogView.findViewById<View>(R.id.cancel_button).setOnClickListener {
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.save_button).setOnClickListener {
            saveAndClose()
        }
        dialog.show()
    }

    // ── Delete ───────────────────────────────────────────────────────────────

    private fun confirmDelete(group: DocGroup) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_group_delete, null)
        dialogView.findViewById<TextView>(R.id.delete_title).text =
            getString(R.string.delete_folder_title, group.name)
        dialogView.findViewById<TextView>(R.id.group_name).text = group.name

        val dialog = createMatteDialog(dialogView)

        dialogView.findViewById<View>(R.id.cancel_button).setOnClickListener {
            dialog.dismiss()
        }
        dialogView.findViewById<View>(R.id.delete_button).setOnClickListener {
            dialog.dismiss()
            deleteGroup(group)
        }
        dialog.show()
    }

    private fun deleteGroup(group: DocGroup) {
        val docBox = ObjectBox.store.boxFor(com.example.semanticreader.model.Document::class.java)
        val docs = docBox.query().equal(Document_.groupId, group.id).build().find()
        docs.forEach { doc -> doc.groupId = 0; doc.toGroup.targetId = 0 }
        docBox.put(docs)
        groupBox.remove(group.id)
        setupRecycler()   // reload full list
    }

    // ── Order ─────────────────────────────────────────────────────────────────

    private fun persistOrder(ordered: List<DocGroup>) {
        groupBox.put(ordered)
    }
}
