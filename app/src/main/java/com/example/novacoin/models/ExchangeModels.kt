package com.example.novacoin.models

data class ExchangeAdminConfig(
    var brandTitle: String = "NovaCoin Pro [DEMO]",
    var noticeText: String = "📢 টেস্ট মোড: Admin বাটন থেকে সব সিস্টেম ও কয়েন সাপ্লাই কন্ট্রোল করুন",
    var tradingEnabled: Boolean = true,
    var withdrawEnabled: Boolean = true,
    var swapEnabled: Boolean = true,
    var p2pEnabled: Boolean = true,
    var mintingEnabled: Boolean = true,
    var nvcPriceUsd: Double = 2.50,
    var tradingFeePercent: Double = 0.1,
    var annualMintLimit: Long = 1_000_000L,
    var mintedThisYear: Long = 250_000L,
    var mintEndYear: Int = 2036
)

data class CoinAsset(
    val symbol: String,
    val name: String,
    var priceUsd: Double,
    var changePercent: Double,
    var balance: Double,
    val colorHex: String
)

data class FiatCurrency(
    val code: String,
    val symbol: String,
    val ratePerUsd: Double
)
