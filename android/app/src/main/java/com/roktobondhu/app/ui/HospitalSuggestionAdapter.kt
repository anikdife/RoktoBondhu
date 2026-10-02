package com.roktobondhu.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import android.widget.TextView
import com.roktobondhu.app.R
import com.roktobondhu.app.model.FacilitySuggestion

class HospitalSuggestionAdapter(context: Context) : BaseAdapter(), Filterable {
    private val inflater = LayoutInflater.from(context)
    private val items = mutableListOf<FacilitySuggestion>()

    fun replaceAll(suggestions: List<FacilitySuggestion>) {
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
        val view = recycled ?: inflater.inflate(R.layout.item_hospital_suggestion, parent, false)
        val suggestion = getItem(position)
        view.findViewById<TextView>(R.id.tvHospitalSuggestionName).text = suggestion.displayName
        view.findViewById<TextView>(R.id.tvHospitalSuggestionAddress).text = suggestion.locationLabel
        return view
    }

    override fun getFilter(): Filter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults =
            FilterResults().also {
                it.values = items.toList()
                it.count = items.size
            }

        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            notifyDataSetChanged()
        }
    }
}