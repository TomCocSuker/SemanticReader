package com.example.semanticreader.ui

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.DialogFragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.semanticreader.R
import com.example.semanticreader.databinding.DialogEmojiPickerBinding

/**
 * A dialog that shows a searchable grid of emojis.
 * Call [show] on a FragmentManager and provide [onEmojiSelected] callback.
 */
class EmojiPickerDialog : DialogFragment() {

    var onEmojiSelected: ((String) -> Unit)? = null

    // Full categorised emoji list
    private val allEmojis: List<Pair<String, String>> = buildEmojiList()

    private lateinit var binding: DialogEmojiPickerBinding
    private lateinit var emojiAdapter: EmojiAdapter

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        binding = DialogEmojiPickerBinding.inflate(layoutInflater)

        emojiAdapter = EmojiAdapter(allEmojis.map { it.first }) { emoji ->
            onEmojiSelected?.invoke(emoji)
            dismiss()
        }

        binding.emojiRecycler.apply {
            layoutManager = GridLayoutManager(requireContext(), 6)
            adapter = emojiAdapter
            setHasFixedSize(true)
        }

        binding.emojiSearch.addTextChangedListener { editable ->
            val query = editable?.toString()?.trim()?.lowercase() ?: ""
            val filtered = if (query.isEmpty()) {
                allEmojis.map { it.first }
            } else {
                allEmojis.filter { it.second.contains(query) }.map { it.first }
            }
            emojiAdapter.updateData(filtered)
        }

        binding.cancelButton.setOnClickListener { dismiss() }

        return requireContext().createMatteDialog(binding.root, maxWidthDp = 430)
    }

    // ── Adapter ──────────────────────────────────────────────────────────────

    inner class EmojiAdapter(
        private var emojis: List<String>,
        private val onClick: (String) -> Unit
    ) : RecyclerView.Adapter<EmojiAdapter.VH>() {

        inner class VH(view: View) : RecyclerView.ViewHolder(view) {
            // Root view IS the emoji TextView — cast directly
            val tv: TextView = view as TextView
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_emoji, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val emoji = emojis[position]
            holder.tv.text = emoji
            holder.tv.setOnClickListener { onClick(emoji) }
        }

        override fun getItemCount() = emojis.size

        fun updateData(newList: List<String>) {
            emojis = newList
            notifyDataSetChanged()
        }
    }

    // ── Emoji data ────────────────────────────────────────────────────────────

    private fun buildEmojiList(): List<Pair<String, String>> = listOf(
        // Folders & files
        "📁" to "папка folder", "📂" to "открытая папка open folder", "🗂" to "картотека",
        "📚" to "книги books", "📖" to "книга book", "📝" to "заметка note memo",
        "📄" to "документ document", "📃" to "страница page", "📋" to "буфер clipboard",
        "🗒" to "блокнот notepad", "🗓" to "календарь calendar", "📅" to "дата date",
        "📌" to "кнопка pin", "📍" to "метка location pin", "🔖" to "закладка bookmark",
        "🏷" to "ярлык label tag", "🔗" to "ссылка link", "📎" to "скрепка paperclip",

        // Science & study
        "🔬" to "микроскоп science", "🔭" to "телескоп telescope", "⚗" to "химия chemistry",
        "🧪" to "пробирка test tube", "🧬" to "днк dna biology", "🧠" to "мозг brain",
        "💡" to "лампочка idea", "🎓" to "шапочка graduation", "🏫" to "школа school",
        "📐" to "угольник geometry", "📏" to "линейка ruler", "🖊" to "ручка pen",
        "✏" to "карандаш pencil", "🖋" to "перо fountain pen",

        // Tech
        "💻" to "ноутбук laptop", "🖥" to "монитор desktop", "📱" to "телефон phone",
        "⌨" to "клавиатура keyboard", "🖱" to "мышь mouse", "💾" to "дискета floppy",
        "💿" to "диск disc", "🖨" to "принтер printer", "📡" to "антенна antenna",
        "🤖" to "робот robot ai", "⚙" to "шестерёнка gear settings", "🔧" to "гаечный ключ wrench",
        "🔩" to "винт bolt", "🛠" to "инструменты tools",

        // Art & media
        "🎨" to "палитра art painting", "🖼" to "картина picture", "📸" to "фото photo camera",
        "🎬" to "кино cinema movie", "🎵" to "музыка music note", "🎶" to "ноты notes",
        "🎮" to "игра game", "🃏" to "карта card", "🎭" to "театр theatre",
        "🎤" to "микрофон microphone", "📻" to "радио radio",

        // Nature
        "🌿" to "трава nature green", "🌱" to "росток sprout", "🌲" to "дерево tree",
        "🍀" to "клевер clover", "🌸" to "цветок flower", "🌺" to "гибискус hibiscus",
        "🌻" to "подсолнух sunflower", "🍁" to "лист leaf", "🌊" to "волна wave",
        "⛰" to "гора mountain", "🌍" to "земля earth", "🌙" to "луна moon",
        "☀" to "солнце sun", "⭐" to "звезда star", "🌈" to "радуга rainbow",

        // Animals
        "🐶" to "собака dog", "🐱" to "кошка cat", "🦊" to "лиса fox", "🐺" to "волк wolf",
        "🦁" to "лев lion", "🐯" to "тигр tiger", "🐻" to "медведь bear",
        "🦋" to "бабочка butterfly", "🐬" to "дельфин dolphin", "🦅" to "орёл eagle",
        "🐉" to "дракон dragon", "🦄" to "единорог unicorn",

        // Food & drinks
        "☕" to "кофе coffee", "🍵" to "чай tea", "🍎" to "яблоко apple",
        "🍋" to "лимон lemon", "🍇" to "виноград grape", "🍕" to "пицца pizza",
        "🍔" to "бургер burger", "🍰" to "торт cake",

        // Travel & places
        "🏠" to "дом home house", "🏢" to "офис office", "🏛" to "музей museum",
        "🚀" to "ракета rocket", "✈" to "самолёт plane", "🚂" to "поезд train",
        "🌐" to "интернет globe web", "🗺" to "карта map",

        // Symbols & objects
        "❤" to "сердце heart love", "🔥" to "огонь fire hot", "💎" to "алмаз diamond",
        "🏆" to "кубок trophy win", "🎯" to "цель target", "🔑" to "ключ key",
        "🔒" to "замок lock", "⚡" to "молния lightning", "💰" to "деньги money",
        "🎁" to "подарок gift", "🎪" to "цирк circus", "🎠" to "карусель",
        "🧩" to "пазл puzzle", "♟" to "шахматы chess", "🎲" to "кубик dice",

        // Faces & people (useful as category markers)
        "😀" to "улыбка smile", "🤩" to "восхищение star eyes", "🤔" to "думать thinking",
        "💪" to "сила strength muscle", "👑" to "корона crown king",
        "🧑‍💻" to "программист developer coder", "🧑‍🎨" to "художник artist",
        "🧑‍🔬" to "учёный scientist", "🧑‍🏫" to "учитель teacher"
    )
}
