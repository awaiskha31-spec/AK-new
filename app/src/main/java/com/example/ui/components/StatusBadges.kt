package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.*

@Composable
fun PartStatusBadge(status: String, modifier: Modifier = Modifier) {
    val (bgColor, textColor, dotColor, label) = when (status.uppercase()) {
        "PENDING" -> Quadruple(StatusRedBg, StatusRedPending, StatusRedPending, "PENDING")
        "ORDERED" -> Quadruple(StatusYellowBg, StatusYellowOrdered, StatusYellowOrdered, "ORDERED")
        "RECEIVED" -> Quadruple(StatusBlueBg, StatusBlueReceived, StatusBlueReceived, "RECEIVED")
        "INSTALLED" -> Quadruple(StatusGreenBg, StatusGreenInstalled, StatusGreenInstalled, "INSTALLED")
        "RETURNED" -> Quadruple(StatusPurpleReturnBg, StatusPurpleReturn, StatusPurpleReturn, "RETURNED")
        else -> Quadruple(Color(0xFFF3F4F6), Color(0xFF4B5563), Color(0xFF9CA3AF), status)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .border(0.8.dp, textColor.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                color = textColor,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun PriorityBadge(priority: String, modifier: Modifier = Modifier) {
    val isVor = priority.equals("vor", ignoreCase = true)
    val (bg, txt) = when (priority.lowercase()) {
        "vor" -> Pair(Color(0xFF991B1B), Color.White)
        "urgent" -> Pair(Color(0xFFFEE2E2), Color(0xFFDC2626))
        "high" -> Pair(Color(0xFFFEF3C7), Color(0xFFD97706))
        else -> Pair(Color(0xFFF1F5F9), Color(0xFF475569))
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .then(
                if (isVor) Modifier.border(1.dp, Color(0xFFFCA5A5), RoundedCornerShape(6.dp))
                else Modifier
            )
            .padding(horizontal = if (isVor) 7.dp else 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = priority.uppercase(),
            color = txt,
            fontSize = if (isVor) 10.sp else 9.5.sp,
            fontWeight = if (isVor) FontWeight.Black else FontWeight.SemiBold,
            letterSpacing = if (isVor) 0.6.sp else 0.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun VehicleStatusBadge(status: String, modifier: Modifier = Modifier) {
    val (bg, txt) = when (status) {
        "Purchased" -> Pair(Color(0xFFEDE9FE), Color(0xFF6D28D9))
        "Inspection Pending" -> Pair(Color(0xFFFEF3C7), Color(0xFFB45309))
        "Estimate Pending" -> Pair(Color(0xFFFFEDD5), Color(0xFFC2410C))
        "Parts Pending" -> Pair(Color(0xFFFEE2E2), Color(0xFFDC2626))
        "Repair Started" -> Pair(Color(0xFFDBEAFE), Color(0xFF1D4ED8))
        "Repair Completed" -> Pair(Color(0xFFE0E7FF), Color(0xFF4338CA))
        "Ready for Delivery" -> Pair(Color(0xFFD1FAE5), Color(0xFF047857))
        "Delivered" -> Pair(Color(0xFFDCFCE7), Color(0xFF15803D))
        else -> Pair(Color(0xFFF3F4F6), Color(0xFF374151))
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = status,
            color = txt,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
