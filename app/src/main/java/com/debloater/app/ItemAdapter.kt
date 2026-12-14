package com.debloater.app

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ItemAdapter(
    private var items: List<Catalog.Item>,
    private val selected: MutableSet<String>,
    private val onChanged: () -> Unit
) : RecyclerView.Adapter<ItemAdapter.VH>() {

    fun submit(newItems: List<Catalog.Item>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(android.R.layout.simple_list_item_2, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val title = holder.itemView.findViewById<TextView>(android.R.id.text1)
        val sub = holder.itemView.findViewById<TextView>(android.R.id.text2)
        val prefix = when (item.risk) { "safe" -> "[SAFE]" "use" -> "[YOU MAY USE]" else -> "[DATA]" }
        val action = item.action.uppercase()
        val badge = if (item.downloaded) " DOWNLOADED" else ""
        title.text = "$prefix $action$badge  ${item.name}"
        sub.text = "${item.pkg}\n${item.summary}\n${item.why}"

        val color = when {
            item.action == "manual" -> Color.parseColor("#666666")
            item.risk == "safe" -> Color.parseColor("#1B5E20")
            item.risk == "use" -> Color.parseColor("#8A5A00")
            else -> Color.parseColor("#7A2E2E")
        }
        title.setTextColor(color)

        // Use check state via click on whole row; simple_list_item_2 has no checkbox, so toggle by click.
        val isSelected = item.id in selected
        title.text = (if (isSelected) "☑ " else "☐ ") + title.text.toString()
        holder.itemView.alpha = if (item.action == "manual") 0.6f else 1.0f

        holder.itemView.setOnClickListener {
            if (item.action == "manual") return@setOnClickListener
            if (item.id in selected) selected.remove(item.id) else selected.add(item.id)
            notifyItemChanged(holder.bindingAdapterPosition)
            onChanged()
        }
        holder.itemView.setOnLongClickListener {
            // show full why in a dialog-like toast replacement by expanding (simple)
            Alert.show(holder.itemView.context, item.name, "Package: ${item.pkg}\nAction: ${item.action}\nRisk: ${item.risk}\nRestorable: ${item.restorable}\n\n${item.summary}\n\n${item.why}")
            true
        }
    }

    class VH(v: View) : RecyclerView.ViewHolder(v)
}

object Alert {
    fun show(context: android.content.Context, title: String, message: String) {
        androidx.appcompat.app.AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }
}
