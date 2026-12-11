package uz.nukus.antiradar.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import uz.nukus.antiradar.R
import uz.nukus.antiradar.data.AppLanguage
import uz.nukus.antiradar.data.AppStrings
import uz.nukus.antiradar.model.RadarCamera
import java.util.Locale

class CameraAdapter(
    private val onCameraClick: (RadarCamera) -> Unit,
    private val onDeleteClick: (RadarCamera) -> Unit
) : RecyclerView.Adapter<CameraAdapter.CameraViewHolder>() {

    private var items: List<RadarCamera> = emptyList()
    private var isNightMode: Boolean = true
    private var appLanguage: AppLanguage = AppLanguage.UZ

    fun submitList(list: List<RadarCamera>) {
        val old = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = old.size
            override fun getNewListSize(): Int = list.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean =
                old[oldPos].id == list[newPos].id
            override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean =
                old[oldPos] == list[newPos]
        })
        items = list
        diff.dispatchUpdatesTo(this)
    }

    fun setNightMode(night: Boolean) {
        if (isNightMode != night) {
            isNightMode = night
            notifyDataSetChanged()
        }
    }

    fun setAppLanguage(lang: AppLanguage) {
        if (appLanguage != lang) {
            appLanguage = lang
            notifyDataSetChanged()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CameraViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_camera, parent, false)
        return CameraViewHolder(view)
    }

    override fun onBindViewHolder(holder: CameraViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class CameraViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvSpeed: TextView = itemView.findViewById(R.id.tvItemSpeed)
        private val tvName: TextView = itemView.findViewById(R.id.tvItemName)
        private val tvCoords: TextView = itemView.findViewById(R.id.tvItemCoords)
        private val btnDelete: TextView = itemView.findViewById(R.id.btnItemDelete)

        fun bind(camera: RadarCamera) {
            val ctx = itemView.context
            if (isNightMode) {
                itemView.setBackgroundResource(R.drawable.bg_card_dark)
                tvName.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                tvCoords.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            } else {
                itemView.setBackgroundColor(Color.WHITE)
                tvName.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary_light))
                tvCoords.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary_light))
            }

            tvSpeed.text = camera.speedLimit.toString()
            tvName.text = "${camera.name} • ${AppStrings.cameraLabel(camera.type, appLanguage)}"
            val srcLabel = when (camera.source) {
                "user" -> when (appLanguage) {
                    AppLanguage.UZ -> "Shaxsiy"
                    AppLanguage.KAA -> "Jeke"
                    AppLanguage.RU -> "Личная"
                    AppLanguage.EN -> "Custom"
                }
                else -> camera.source.uppercase()
            }
            tvCoords.text = String.format(
                Locale.US,
                "%.5f, %.5f • %s",
                camera.lat,
                camera.lon,
                srcLabel
            )

            btnDelete.text = when (appLanguage) {
                AppLanguage.UZ -> "O'chirish"
                AppLanguage.KAA -> "Óshiriw"
                AppLanguage.RU -> "Удалить"
                AppLanguage.EN -> "Delete"
            }

            itemView.setOnClickListener { onCameraClick(camera) }
            btnDelete.visibility = View.VISIBLE
            btnDelete.setOnClickListener { onDeleteClick(camera) }
        }
    }
}
