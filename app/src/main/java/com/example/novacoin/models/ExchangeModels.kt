package com.example.novacoin.models

data class ExchangeAdminConfig(
    var brandTitle: String = "NovaCoin Pro [DEMO]",
    var noticeText: String = "📢 ডেমো এক্সচেঞ্জ: Chart, OrderBook, P2P, Earn ও Admin সিস্টেম চালু",
    var tradingEnabled: Boolean = true,
    var withdrawEnabled: Boolean = true,
    var swapEnabled: Boolean = true,
    var p2pEnabled: Boolean = true,
    var stakingEnabled: Boolean = true,
    var mintingEnabled: Boolean = true,
    var kycRequired: Boolean = false,
    var nvcPriceUsd: Double = 2.50,
    var tradingFeePercent: Double = 0.1,
    var stakingApyPercent: Double = 15.0,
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

data class OpenLimitOrder(
    val id: Long,
    val symbol: String,
    val isBuy: Boolean,
    val limitPriceUsd: Double,
    val amount: Double
)
