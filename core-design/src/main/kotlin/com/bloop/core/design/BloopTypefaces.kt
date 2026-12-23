package com.bloop.core.design

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat

/**
 * Shared Android Typeface cache for pure View overlay surfaces.
 * Loaded once per process and reused across every Canvas draw pass.
 */
object BloopTypefaces {
    @Volatile private var fredokaBold: Typeface? = null
    @Volatile private var montserratRegular: Typeface? = null
    @Volatile private var montserratMedium: Typeface? = null
    @Volatile private var montserratSemiBold: Typeface? = null
    @Volatile private var montserratBold: Typeface? = null

    fun fredokaBold(context: Context): Typeface =
        fredokaBold ?: synchronized(this) {
            fredokaBold ?: (ResourcesCompat.getFont(context, R.font.fredoka_variable) ?: Typeface.DEFAULT_BOLD)
                .let { Typeface.create(it, Typeface.BOLD) }
                .also { fredokaBold = it }
        }

    fun montserratRegular(context: Context): Typeface =
        montserratRegular ?: synchronized(this) {
            montserratRegular ?: (ResourcesCompat.getFont(context, R.font.montserrat_regular) ?: Typeface.DEFAULT)
                .also { montserratRegular = it }
        }

    fun montserratMedium(context: Context): Typeface =
        montserratMedium ?: synchronized(this) {
            montserratMedium ?: (ResourcesCompat.getFont(context, R.font.montserrat_medium) ?: Typeface.DEFAULT)
                .also { montserratMedium = it }
        }

    fun montserratSemiBold(context: Context): Typeface =
        montserratSemiBold ?: synchronized(this) {
            montserratSemiBold ?: (ResourcesCompat.getFont(context, R.font.montserrat_semibold) ?: Typeface.DEFAULT_BOLD)
                .also { montserratSemiBold = it }
        }

    fun montserratBold(context: Context): Typeface =
        montserratBold ?: synchronized(this) {
            montserratBold ?: (ResourcesCompat.getFont(context, R.font.montserrat_bold) ?: Typeface.DEFAULT_BOLD)
                .also { montserratBold = it }
        }
}
