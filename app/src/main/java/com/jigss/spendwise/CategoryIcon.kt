package com.jigss.spendwise

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun CategoryIcon(category: String, sizeDp: Int = 22) {
    val vector = when (category) {
        "Income" -> Icons.Rounded.Payments
        "Food & Dining" -> Icons.Rounded.Restaurant
        "Shopping" -> Icons.Rounded.ShoppingBag
        "Transport" -> Icons.Rounded.DirectionsCar
        "Entertainment" -> Icons.Rounded.Movie
        "Grocery" -> Icons.Rounded.ShoppingCart
        "Bills" -> Icons.Rounded.ReceiptLong
        "Health" -> Icons.Rounded.MedicalServices
        "Personal use" -> Icons.Rounded.Person
        else -> Icons.Rounded.Category
    }

    Icon(
        imageVector = vector,
        contentDescription = category,
        tint = categoryTint(category),
        modifier = Modifier.size(sizeDp.dp)
    )
}