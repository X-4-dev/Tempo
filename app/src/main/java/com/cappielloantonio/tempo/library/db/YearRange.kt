package com.cappielloantonio.tempo.library.db

/** The oldest and newest album year in a range (a query result; both null without albums). */
data class YearRange(val first: Int?, val last: Int?)
