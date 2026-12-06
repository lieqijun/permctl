package com.lieqijun.permctl

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import com.lieqijun.permctl.databinding.ItemRowBinding

/**
 * 所有列表共用这一个适配器：应用、权限、规则、日志都渲染成同一套「两行 + 右侧徽标」。
 * 少写三个适配器，也保证四处的视觉一致。
 */
class RowAdapter(private val ctx: Context) : BaseAdapter() {

    private val items = ArrayList<ListItem>()

    fun submit(list: List<ListItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size

    override fun getItem(position: Int): Any = items[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view: View
        val bind: ItemRowBinding
        if (convertView == null) {
            view = LayoutInflater.from(ctx).inflate(R.layout.item_row, parent, false)
            bind = ItemRowBinding.bind(view)
            view.tag = bind
        } else {
            view = convertView
            bind = view.tag as ItemRowBinding
        }

        val item = items[position]

        if (item.header) {
            view.setBackgroundColor(ctx.getColor(R.color.header_bg))
            bind.tvTitle.text = item.title
            bind.tvTitle.setTextColor(ctx.getColor(R.color.text_secondary))
            bind.tvTitle.textSize = 12f
            bind.tvSub.visibility = View.GONE
            bind.tvBadge.visibility = View.GONE
            bind.ivIcon.visibility = View.GONE
            bind.vDivider.visibility = View.VISIBLE
            return view
        }

        // 多选时整行底色加深。靠颜色表达选中，不用勾选框 —— 行本身就有两行文字，
        // 再加个框既挤又难看。
        view.setBackgroundColor(
            ctx.getColor(if (item.highlight) R.color.selected else R.color.card)
        )
        bind.tvTitle.text = item.title
        bind.tvTitle.setTextColor(ctx.getColor(R.color.text_primary))
        bind.tvTitle.textSize = 14f

        if (item.sub.isEmpty()) {
            bind.tvSub.visibility = View.GONE
        } else {
            bind.tvSub.text = item.sub
            bind.tvSub.visibility = View.VISIBLE
        }

        if (item.badge.isEmpty()) {
            bind.tvBadge.visibility = View.GONE
        } else {
            bind.tvBadge.text = item.badge
            bind.tvBadge.setTextColor(
                if (item.badgeColor != 0) item.badgeColor else ctx.getColor(R.color.text_secondary)
            )
            bind.tvBadge.visibility = View.VISIBLE
        }

        val icon = item.icon
        if (icon == null) {
            bind.ivIcon.visibility = View.GONE
        } else {
            bind.ivIcon.setImageDrawable(icon)
            bind.ivIcon.visibility = View.VISIBLE
        }

        bind.vDivider.visibility = View.VISIBLE
        return view
    }
}
