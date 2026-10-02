package com.roktobondhu.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import android.widget.TextView
import com.roktobondhu.app.model.FacilityAreaSuggestion

/** Network results are already filtered by the server. Returning the complete
 * result set here prevents Android's second, asynchronous text filter from
 * hiding valid area labels just before the dropdown opens. */
class AreaSuggestionAdapter(context: Context) : BaseAdapter(), Filterable {
    private val inflater = LayoutInflater.from(context)
    private val items = mutableListOf<FacilityAreaSuggestion>()

    fun replaceAll(suggestions: List<FacilityAreaSuggestion>) {
        items.clear()
        items.addAll(suggestions)
        notifyDataSetChanged()
    }

    fun clearItems() {
        items.clear()
        notifyDataSetChanged()
    }

    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
        val view = recycled ?: inflater.inflate(android.R.layout.simple_dropdown_item_1line, parent, false)
        (view as TextView).text = getItem(position).label
        return view
    }

    override fun getFilter(): Filter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?) = FilterResults().also {
            it.values = items.toList()
            it.count = items.size
        }

        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            notifyDataSetChanged()
        }
    }
}
