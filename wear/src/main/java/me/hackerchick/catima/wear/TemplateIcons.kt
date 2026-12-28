package me.hackerchick.catima.wear

import com.llollcat.catimaplus.wear.R

fun templateDrawableRes(iconId: String?): Int? = when (iconId) {
    "template:coffee" -> R.drawable.card_template_coffee
    "template:shopping_cart" -> R.drawable.card_template_shopping_cart
    "template:gift" -> R.drawable.card_template_gift
    "template:restaurant" -> R.drawable.card_template_restaurant
    "template:fuel" -> R.drawable.card_template_fuel
    "template:fitness" -> R.drawable.card_template_fitness
    "template:flight" -> R.drawable.card_template_flight
    "template:movie" -> R.drawable.card_template_movie
    "template:hotel" -> R.drawable.card_template_hotel
    "template:pharmacy" -> R.drawable.card_template_pharmacy
    "template:card" -> R.drawable.card_template_card
    else -> null
}
