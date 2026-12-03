package com.example.novacoin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.novacoin.models.CoinAsset
import com.example.novacoin.models.ExchangeAdminConfig
import com.example.novacoin.models.FiatCurrency
import com.example.novacoin.models.OpenLimitOrder
import com.example.novacoin.views.CandlestickChartView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private var config = ExchangeAdminConfig()
    private var isBuyMode = true
    private var isLimitOrder = false
    private var selectedTradeCoinIndex = 0 // 0 = NVC
    private var stakedNvc = 0.0
    private var kycVerified = true
    private var txLog = mutableListOf<String>()
    private val openOrders = mutableListOf<OpenLimitOrder>()

    private val fiatCurrencies = listOf(
        FiatCurrency("BDT", "৳", 120.0),
        FiatCurrency("USD", "$", 1.0),
        FiatCurrency("EUR", "€", 0.92),
        FiatCurrency("GBP", "£", 0.79),
        FiatCurrency("INR", "₹", 84.5),
        FiatCurrency("SAR", "﷼", 3.75),
        FiatCurrency("AED", "د.إ", 3.67),
        FiatCurrency("MYR", "RM", 4.45),
        FiatCurrency("SGD", "S$", 1.34),
        FiatCurrency("JPY", "¥", 150.0)
    )
    private var selectedFiat = fiatCurrencies[0]

    private val coins = mutableListOf(
        CoinAsset("NVC", "NovaCoin (নিজস্ব)", 2.50, 12.4, 200.0, "#F0B90B"),
        CoinAsset("USDT", "Tether USD", 1.00, 0.01, 500.0, "#26A17B"),
        CoinAsset("BTC", "Bitcoin", 96500.0, 2.35, 0.005, "#F7931A"),
        CoinAsset("ETH", "Ethereum", 3450.0, -1.12, 0.12, "#627EEA"),
        CoinAsset("BNB", "BNB", 650.0, 3.80, 0.50, "#F3BA2F"),
        CoinAsset("SOL", "Solana", 215.0, 4.90, 2.0, "#9945FF")
    )

    private lateinit var tabHome: View
    private lateinit var tabMarkets: View
    private lateinit var tabTrade: View
    private lateinit var tabWallet: View
    private lateinit var btnCurrencySwitch: Button
    private lateinit var tvNoticeBar: TextView
    private lateinit var tvBrandTitle: TextView
    private lateinit var bottomNav: BottomNavigationView
    private lateinit var candleChart: CandlestickChartView

    private val orderBookHandler = Handler(Looper.getMainLooper())
    private val orderBookRunnable = object : Runnable {
        override fun run() {
            if (tabTrade.visibility == View.VISIBLE) {
                renderOrderBook()
            }
            orderBookHandler.postDelayed(this, 2500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tabHome = findViewById(R.id.tabHome)
        tabMarkets = findViewById(R.id.tabMarkets)
        tabTrade = findViewById(R.id.tabTrade)
        tabWallet = findViewById(R.id.tabWallet)
        btnCurrencySwitch = findViewById(R.id.btnCurrencySwitch)
        tvNoticeBar = findViewById(R.id.tvNoticeBar)
        tvBrandTitle = findViewById(R.id.tvBrandTitle)
        bottomNav = findViewById(R.id.bottomNav)
        candleChart = findViewById(R.id.candleChart)

        setupHomeActions()
        setupMarketsTab()
        setupTradeTab()
        setupWalletTab()

        btnCurrencySwitch.setOnClickListener { showCurrencyPicker() }
        findViewById<Button>(R.id.btnAdminPanel).setOnClickListener { showAdminControlDialog() }

        bottomNav.setOnItemSelectedListener { item ->
            tabHome.visibility = if (item.itemId == R.id.nav_home) View.VISIBLE else View.GONE
            tabMarkets.visibility = if (item.itemId == R.id.nav_markets) View.VISIBLE else View.GONE
            tabTrade.visibility = if (item.itemId == R.id.nav_trade) View.VISIBLE else View.GONE
            tabWallet.visibility = if (item.itemId == R.id.nav_wallet) View.VISIBLE else View.GONE
            if (item.itemId == R.id.nav_trade) {
                candleChart.setBasePrice(coins[selectedTradeCoinIndex].priceUsd)
            }
            refreshAllScreens()
            true
        }

        if (FirebaseApp.getApps(this).isNotEmpty()) {
            FirebaseFirestore.getInstance().collection("exchange_config").document("main")
                .addSnapshotListener { snap, _ ->
                    snap?.toObject(ExchangeAdminConfig::class.java)?.let {
                        config = it
                        coins[0].priceUsd = it.nvcPriceUsd
                        refreshAllScreens()
                    }
                }
        }

        candleChart.setBasePrice(coins[0].priceUsd)
        refreshAllScreens()
        fetchLiveMarketPrices()
    }

    override fun onResume() {
        super.onResume()
        orderBookHandler.post(orderBookRunnable)
    }

    override fun onPause() {
        super.onPause()
        orderBookHandler.removeCallbacks(orderBookRunnable)
    }

    private fun fetchLiveMarketPrices() {
        Thread {
            try {
                val url = URL("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum,binancecoin,solana&vs_currencies=usd&include_24hr_change=true")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                fun applyCoin(symbol: String, key: String) {
                    if (json.has(key)) {
                        val obj = json.getJSONObject(key)
                        val price = obj.optDouble("usd", 0.0)
                        val change = obj.optDouble("usd_24h_change", 0.0)
                        coins.find { it.symbol == symbol }?.let {
                            if (price > 0) it.priceUsd = price
                            it.changePercent = String.format(Locale.US, "%.2f", change).toDoubleOrNull() ?: it.changePercent
                        }
                    }
                }
                applyCoin("BTC", "bitcoin")
                applyCoin("ETH", "ethereum")
                applyCoin("BNB", "binancecoin")
                applyCoin("SOL", "solana")

                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        candleChart.setBasePrice(coins[selectedTradeCoinIndex].priceUsd)
                        refreshAllScreens()
                    }
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun formatFiat(usdAmount: Double): String {
        val converted = usdAmount * selectedFiat.ratePerUsd
        return String.format(Locale.US, "%s %,.2f", selectedFiat.symbol, converted)
    }

    private fun totalPortfolioUsd(): Double = coins.sumOf { it.balance * it.priceUsd } + (stakedNvc * coins[0].priceUsd)

    private fun makeBadge(colorHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(colorHex))
        }
    }

    private fun showCurrencyPicker() {
        val labels = fiatCurrencies.map { "${it.code} (${it.symbol}) — 1 USD = ${it.ratePerUsd}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("যেকোনো দেশের কারেন্সি বেছে নিন")
            .setItems(labels) { _, which ->
                selectedFiat = fiatCurrencies[which]
                btnCurrencySwitch.text = "${selectedFiat.code} ▾"
                refreshAllScreens()
            }
            .show()
    }

    private fun setupHomeActions() {
        findViewById<TextView>(R.id.tvKycBadge).setOnClickListener {
            kycVerified = !kycVerified
            refreshAllScreens()
            Toast.makeText(this, "KYC স্ট্যাটাস পরিবর্তন হয়েছে (Demo)", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnQuickDeposit).setOnClickListener { showNetworkDepositDialog() }
        findViewById<Button>(R.id.btnQuickWithdraw).setOnClickListener {
            if (!config.withdrawEnabled) Toast.makeText(this, "অ্যাডমিন থেকে উইথড্র বন্ধ আছে!", Toast.LENGTH_SHORT).show()
            else if (config.kycRequired && !kycVerified) Toast.makeText(this, "উইথড্র করতে KYC ভেরিফাই করুন!", Toast.LENGTH_LONG).show()
            else doDemoSend("উইথড্র")
        }
        findViewById<Button>(R.id.btnQuickSwap).setOnClickListener {
            if (!config.swapEnabled) Toast.makeText(this, "অ্যাডমিন থেকে কনভার্ট/সোয়াপ বন্ধ আছে!", Toast.LENGTH_SHORT).show()
            else showConvertCoinDialog()
        }
        findViewById<Button>(R.id.btnQuickP2p).setOnClickListener {
            if (!config.p2pEnabled) Toast.makeText(this, "অ্যাডমিন থেকে P2P বন্ধ আছে!", Toast.LENGTH_SHORT).show()
            else showP2pMarketDialog()
        }
        findViewById<Button>(R.id.btnQuickEarn).setOnClickListener {
            if (!config.stakingEnabled) Toast.makeText(this, "অ্যাডমিন থেকে স্টেকিং বন্ধ আছে!", Toast.LENGTH_SHORT).show()
            else showEarnStakingDialog()
        }
        findViewById<Button>(R.id.btnQuickHistory).setOnClickListener {
            val msg = if (txLog.isEmpty()) "এখনো কোনো লেনদেন হয়নি।" else txLog.joinToString("\n\n")
            AlertDialog.Builder(this).setTitle("লেনদেন হিস্ট্রি (Demo)").setMessage(msg).setPositiveButton("ঠিক আছে", null).show()
        }

        findViewById<Button>(R.id.btnMintYearly).setOnClickListener {
            if (!config.mintingEnabled) {
                Toast.makeText(this, "অ্যাডমিন থেকে কয়েন তৈরি বন্ধ আছে!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val remaining = config.annualMintLimit - config.mintedThisYear
            if (remaining < 10_000) {
                Toast.makeText(this, "এই বছরের সাপ্লাই লিমিট শেষ!", Toast.LENGTH_SHORT).show()
            } else {
                config.mintedThisYear += 10_000
                coins[0].balance += 100.0
                txLog.add(0, "Mint: +10,000 NVC সাপ্লাই তৈরি (ওয়ালেটে +100 NVC)")
                refreshAllScreens()
                Toast.makeText(this, "নতুন কয়েন তৈরি সফল!", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<Button>(R.id.btnBurnCoins).setOnClickListener {
            if (coins[0].balance >= 50.0) {
                coins[0].balance -= 50.0
                if (config.mintedThisYear >= 50) config.mintedThisYear -= 50
                txLog.add(0, "Burn: 50 NVC কমানো হয়েছে")
                refreshAllScreens()
                Toast.makeText(this, "50 NVC বার্ন করা হয়েছে!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "পর্যাপ্ত NVC নেই", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showNetworkDepositDialog() {
        val networks = arrayOf(
            "BEP20 (BNB Smart Chain) — 0xNVC9482BSC7719F18A",
            "ERC20 (Ethereum) — 0xNVC9482ETH7719F18A",
            "TRC20 (TRON) — TNVC9482TRC7719F18A",
            "NovaChain (NVC Native) — nvc1q9482native7719"
        )
        AlertDialog.Builder(this)
            .setTitle("ডিপোজিট নেটওয়ার্ক বেছে নিন (Demo)")
            .setItems(networks) { _, idx ->
                val addr = networks[idx].substringAfter("— ")
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("DepositAddr", addr))
                coins[1].balance += 500.0
                txLog.add(0, "Deposit: +500 USDT via ${networks[idx].substringBefore(" —")}")
                refreshAllScreens()
                Toast.makeText(this, "অ্যাড্রেস কপি হয়েছে & +500 USDT ডেমো ডিপোজিট যুক্ত!", Toast.LENGTH_LONG).show()
            }
            .show()
    }

    private fun showConvertCoinDialog() {
        val tradable = coins.filter { it.symbol != "USDT" }
        val names = tradable.map { "100 USDT ➜ ${it.symbol} (দাম: ${formatFiat(it.priceUsd)})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("তাৎক্ষণিক কনভার্ট (100 USDT Swap)")
            .setItems(names) { _, idx ->
                if (coins[1].balance >= 100.0) {
                    val target = tradable[idx]
                    val got = 100.0 / target.priceUsd
                    coins[1].balance -= 100.0
                    target.balance += got
                    txLog.add(0, "Convert: 100 USDT ➜ ${String.format(Locale.US, "%.4f", got)} ${target.symbol}")
                    refreshAllScreens()
                    Toast.makeText(this, "${String.format(Locale.US, "%.4f", got)} ${target.symbol} পাওয়া গেছে!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "কনভার্টের জন্য অন্তত 100 USDT প্রয়োজন!", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun showP2pMarketDialog() {
        val rate = selectedFiat.ratePerUsd
        val sym = selectedFiat.symbol
        val merchants = arrayOf(
            "BD Fast Trader (bKash/Nagad • 99%) — Buy 100 USDT @ $sym${String.format(Locale.US, "%.2f", rate)}/USDT",
            "Global P2P Desk (Bank Transfer • 98%) — Buy 50 NVC @ $sym${String.format(Locale.US, "%.2f", config.nvcPriceUsd * rate)}/NVC",
            "Express CashOut (Sell 100 USDT • 97%) — Receive $sym${String.format(Locale.US, "%.2f", 100 * rate)}"
        )
        AlertDialog.Builder(this)
            .setTitle("P2P মার্কেটপ্লেস (${selectedFiat.code} Escrow Demo)")
            .setItems(merchants) { _, which ->
                when (which) {
                    0 -> {
                        coins[1].balance += 100.0
                        txLog.add(0, "P2P Buy: +100 USDT (${selectedFiat.code} Demo)")
                        Toast.makeText(this, "P2P থেকে +100 USDT ওয়ালেটে যুক্ত হয়েছে!", Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        coins[0].balance += 50.0
                        txLog.add(0, "P2P Buy: +50 NVC (${selectedFiat.code} Demo)")
                        Toast.makeText(this, "P2P থেকে +50 NVC ওয়ালেটে যুক্ত হয়েছে!", Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        if (coins[1].balance >= 100.0) {
                            coins[1].balance -= 100.0
                            txLog.add(0, "P2P Sell: -100 USDT (${selectedFiat.code} Demo)")
                            Toast.makeText(this, "P2P তে 100 USDT বিক্রি সম্পন্ন!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "পর্যাপ্ত USDT নেই", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                refreshAllScreens()
            }
            .setNegativeButton("বন্ধ করুন", null)
            .show()
    }

    private fun showEarnStakingDialog() {
        val options = arrayOf(
            "🔒 50 NVC স্টেক করুন (${config.stakingApyPercent}% APY)",
            "🎁 স্টেকিং রিওয়ার্ড ক্লেইম করুন (+5 NVC Demo)",
            "🔓 স্টেক করা $stakedNvc NVC আনলক (Unstake) করুন"
        )
        AlertDialog.Builder(this)
            .setTitle("আর্ন / স্টেকিং (বর্তমান স্টেক: $stakedNvc NVC)")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        if (coins[0].balance >= 50.0) {
                            coins[0].balance -= 50.0
                            stakedNvc += 50.0
                            txLog.add(0, "Stake: 50 NVC @ ${config.stakingApyPercent}% APY")
                            Toast.makeText(this, "50 NVC স্টেক করা হয়েছে!", Toast.LENGTH_SHORT).show()
                        } else Toast.makeText(this, "পর্যাপ্ত NVC নেই", Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        if (stakedNvc > 0) {
                            coins[0].balance += 5.0
                            txLog.add(0, "Earn Reward: +5.0 NVC Claimed")
                            Toast.makeText(this, "+5 NVC রিওয়ার্ড ওয়ালেটে যুক্ত হয়েছে!", Toast.LENGTH_SHORT).show()
                        } else Toast.makeText(this, "আগে অন্তত 50 NVC স্টেক করুন", Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        if (stakedNvc > 0) {
                            coins[0].balance += stakedNvc
                            txLog.add(0, "Unstake: +$stakedNvc NVC Returned")
                            stakedNvc = 0.0
                            Toast.makeText(this, "সব স্টেক করা NVC ফেরত এসেছে!", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                refreshAllScreens()
            }
            .show()
    }

    private fun setupMarketsTab() {
        val rv = findViewById<RecyclerView>(R.id.rvMarkets)
        val etSearch = findViewById<EditText>(R.id.etMarketSearch)
        rv.layoutManager = LinearLayoutManager(this)
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = renderMarketsList(s?.toString() ?: "")
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    private fun renderMarketsList(query: String) {
        val rv = findViewById<RecyclerView>(R.id.rvMarkets)
        val filtered = if (query.isBlank()) coins else coins.filter {
            it.symbol.contains(query, true) || it.name.contains(query, true)
        }
        rv.adapter = CoinAdapter(filtered, showBalance = false) { coin ->
            val idx = coins.indexOfFirst { it.symbol == coin.symbol && it.symbol != "USDT" }
            if (idx >= 0) selectedTradeCoinIndex = idx
            candleChart.setBasePrice(coins[selectedTradeCoinIndex].priceUsd)
            bottomNav.selectedItemId = R.id.nav_trade
        }
    }

    private fun setupTradeTab() {
        val btnPair = findViewById<Button>(R.id.btnTradePairSwitch)
        val btnBuy = findViewById<Button>(R.id.btnBuyMode)
        val btnSell = findViewById<Button>(R.id.btnSellMode)
        val btnType = findViewById<Button>(R.id.btnOrderType)
        val etLimit = findViewById<EditText>(R.id.etLimitPrice)
        val etAmt = findViewById<EditText>(R.id.etTradeAmount)
        val btnExec = findViewById<Button>(R.id.btnExecuteTrade)

        btnPair.setOnClickListener {
            val pairs = coins.mapIndexedNotNull { idx, c -> if (c.symbol != "USDT") idx to "${c.symbol}/USDT" else null }
            AlertDialog.Builder(this)
                .setTitle("ট্রেডিং পেয়ার বেছে নিন")
                .setItems(pairs.map { it.second }.toTypedArray()) { _, i ->
                    selectedTradeCoinIndex = pairs[i].first
                    candleChart.setBasePrice(coins[selectedTradeCoinIndex].priceUsd)
                    refreshAllScreens()
                }
                .show()
        }

        btnType.setOnClickListener {
            isLimitOrder = !isLimitOrder
            btnType.text = if (isLimitOrder) "Limit Order ▾" else "Market Order ▾"
            etLimit.visibility = if (isLimitOrder) View.VISIBLE else View.GONE
            if (isLimitOrder) etLimit.setText(String.format(Locale.US, "%.2f", coins[selectedTradeCoinIndex].priceUsd))
            updateTradeTotalPreview()
        }

        fun updateModeUI() {
            val activeCoin = coins[selectedTradeCoinIndex]
            btnBuy.backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (isBuyMode) "#0ECB81" else "#2B3139"))
            btnBuy.setTextColor(Color.parseColor(if (isBuyMode) "#0B0E11" else "#EAECEF"))
            btnSell.backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (!isBuyMode) "#F6465D" else "#2B3139"))
            btnSell.setTextColor(Color.parseColor(if (!isBuyMode) "#FFFFFF" else "#EAECEF"))
            btnExec.backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (isBuyMode) "#0ECB81" else "#F6465D"))
            btnExec.setTextColor(Color.parseColor(if (isBuyMode) "#0B0E11" else "#FFFFFF"))
            btnExec.text = if (isBuyMode) "Buy ${activeCoin.symbol}" else "Sell ${activeCoin.symbol}"
            updateTradeTotalPreview()
        }

        btnBuy.setOnClickListener { isBuyMode = true; updateModeUI() }
        btnSell.setOnClickListener { isBuyMode = false; updateModeUI() }

        fun applyPercentage(pct: Double) {
            val activeCoin = coins[selectedTradeCoinIndex]
            val price = if (isLimitOrder) etLimit.text.toString().toDoubleOrNull() ?: activeCoin.priceUsd else activeCoin.priceUsd
            if (price <= 0) return
            val qty = if (isBuyMode) (coins[1].balance * pct * 0.99) / price else activeCoin.balance * pct
            etAmt.setText(String.format(Locale.US, "%.4f", qty))
        }
        findViewById<Button>(R.id.btnPct25).setOnClickListener { applyPercentage(0.25) }
        findViewById<Button>(R.id.btnPct50).setOnClickListener { applyPercentage(0.50) }
        findViewById<Button>(R.id.btnPct75).setOnClickListener { applyPercentage(0.75) }
        findViewById<Button>(R.id.btnPct100).setOnClickListener { applyPercentage(1.0) }

        val watcher = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = updateTradeTotalPreview()
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        }
        etAmt.addTextChangedListener(watcher)
        etLimit.addTextChangedListener(watcher)

        btnExec.setOnClickListener {
            if (!config.tradingEnabled) {
                Toast.makeText(this, "অ্যাডমিন থেকে ট্রেডিং বন্ধ আছে!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val activeCoin = coins[selectedTradeCoinIndex]
            val usdt = coins[1]
            val qty = etAmt.text.toString().toDoubleOrNull() ?: 0.0
            if (qty <= 0) {
                Toast.makeText(this, "সঠিক পরিমাণ লিখুন", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val orderPrice = if (isLimitOrder) etLimit.text.toString().toDoubleOrNull() ?: activeCoin.priceUsd else activeCoin.priceUsd

            // Limit অর্ডার বর্তমান মার্কেটের বাইরে হলে Open Orders-এ বসবে
            if (isLimitOrder && ((isBuyMode && orderPrice < activeCoin.priceUsd) || (!isBuyMode && orderPrice > activeCoin.priceUsd))) {
                openOrders.add(0, OpenLimitOrder(System.currentTimeMillis(), activeCoin.symbol, isBuyMode, orderPrice, qty))
                etAmt.text.clear()
                refreshAllScreens()
                Toast.makeText(this, "Limit অর্ডার Open Orders-এ যুক্ত হয়েছে!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val costUsd = qty * orderPrice
            val feeUsd = costUsd * (config.tradingFeePercent / 100.0)
            if (isBuyMode) {
                if (usdt.balance >= costUsd + feeUsd) {
                    usdt.balance -= (costUsd + feeUsd)
                    activeCoin.balance += qty
                    txLog.add(0, "Spot Buy: +${String.format(Locale.US, "%.4f", qty)} ${activeCoin.symbol}")
                    etAmt.text.clear()
                    refreshAllScreens()
                    Toast.makeText(this, "${activeCoin.symbol} কেনা সম্পন্ন!", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(this, "পর্যাপ্ত USDT নেই!", Toast.LENGTH_SHORT).show()
            } else {
                if (activeCoin.balance >= qty) {
                    activeCoin.balance -= qty
                    usdt.balance += (costUsd - feeUsd)
                    txLog.add(0, "Spot Sell: -${String.format(Locale.US, "%.4f", qty)} ${activeCoin.symbol}")
                    etAmt.text.clear()
                    refreshAllScreens()
                    Toast.makeText(this, "${activeCoin.symbol} বিক্রি সম্পন্ন!", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(this, "পর্যাপ্ত ${activeCoin.symbol} নেই!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun renderOrderBook() {
        val activeCoin = coins[selectedTradeCoinIndex]
        val base = activeCoin.priceUsd
        val asksLayout = findViewById<LinearLayout>(R.id.llOrderBookAsks)
        val bidsLayout = findViewById<LinearLayout>(R.id.llOrderBookBids)
        findViewById<TextView>(R.id.tvOrderBookMidPrice).text = "$${String.format(Locale.US, "%.2f", base)}"

        asksLayout.removeAllViews()
        bidsLayout.removeAllViews()

        for (i in 4 downTo 1) {
            val p = base * (1.0 + i * 0.004 + Random.nextDouble(0.0, 0.002))
            val q = Random.nextDouble(10.0, 250.0)
            val tv = TextView(this).apply {
                text = String.format(Locale.US, "%.2f   |   %.1f", p, q)
                setTextColor(Color.parseColor("#F6465D"))
                textSize = 11f
                setPadding(0, 2, 0, 2)
            }
            asksLayout.addView(tv)
        }
        for (i in 1..4) {
            val p = base * (1.0 - i * 0.004 - Random.nextDouble(0.0, 0.002))
            val q = Random.nextDouble(10.0, 250.0)
            val tv = TextView(this).apply {
                text = String.format(Locale.US, "%.2f   |   %.1f", p, q)
                setTextColor(Color.parseColor("#0ECB81"))
                textSize = 11f
                setPadding(0, 2, 0, 2)
            }
            bidsLayout.addView(tv)
        }
    }

    private fun renderOpenOrders() {
        val ll = findViewById<LinearLayout>(R.id.llOpenOrders)
        ll.removeAllViews()
        if (openOrders.isEmpty()) {
            ll.addView(TextView(this).apply {
                text = "কোনো পেন্ডিং Limit অর্ডার নেই"
                setTextColor(Color.parseColor("#848E9C"))
                textSize = 12f
            })
            return
        }
        for (o in openOrders.toList()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor(Color.parseColor("#1E2329"))
                setPadding(16, 12, 16, 12)
            }
            val info = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = "${if (o.isBuy) "BUY" else "SELL"} ${o.amount} ${o.symbol} @ $${String.format(Locale.US, "%.2f", o.limitPriceUsd)}"
                setTextColor(Color.parseColor(if (o.isBuy) "#0ECB81" else "#F6465D"))
                textSize = 12f
            }
            val btnCancel = Button(this).apply {
                text = "বাতিল"
                textSize = 10f
                setOnClickListener {
                    openOrders.remove(o)
                    renderOpenOrders()
                }
            }
            row.addView(info)
            row.addView(btnCancel)
            ll.addView(row)
        }
    }

    private fun updateTradeTotalPreview() {
        val activeCoin = coins[selectedTradeCoinIndex]
        val qty = findViewById<EditText>(R.id.etTradeAmount).text.toString().toDoubleOrNull() ?: 0.0
        val price = if (isLimitOrder) findViewById<EditText>(R.id.etLimitPrice).text.toString().toDoubleOrNull() ?: activeCoin.priceUsd else activeCoin.priceUsd
        val usdVal = qty * price
        findViewById<TextView>(R.id.tvTradeTotal).text = "মোট: ${formatFiat(usdVal)} ($${String.format(Locale.US, "%.2f", usdVal)})"
    }

    private fun setupWalletTab() {
        findViewById<RecyclerView>(R.id.rvWalletAssets).layoutManager = LinearLayoutManager(this)
        findViewById<Button>(R.id.btnCopyAddress).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Address", "0xNVC9482DEMO7719F18A"))
            Toast.makeText(this, "ওয়ালেট অ্যাড্রেস কপি হয়েছে!", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnDemoDeposit).setOnClickListener { showNetworkDepositDialog() }
        findViewById<Button>(R.id.btnDemoSend).setOnClickListener {
            if (!config.withdrawEnabled) Toast.makeText(this, "অ্যাডমিন থেকে সেন্ড/উইথড্র বন্ধ আছে!", Toast.LENGTH_SHORT).show()
            else doDemoSend("সেন্ড")
        }
    }

    private fun doDemoSend(label: String) {
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "কত NVC $label করবেন?"
        }
        AlertDialog.Builder(this)
            .setTitle("NVC $label (ডেমো)")
            .setView(et)
            .setPositiveButton("পাঠান") { _, _ ->
                val amt = et.text.toString().toDoubleOrNull() ?: 0.0
                if (amt > 0 && coins[0].balance >= amt) {
                    coins[0].balance -= amt
                    txLog.add(0, "$label: -$amt NVC")
                    refreshAllScreens()
                    Toast.makeText(this, "$amt NVC $label সম্পন্ন!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "সঠিক পরিমাণ দিন বা ব্যালেন্স চেক করুন", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun showAdminControlDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_admin_control, null)
        val swTrading = view.findViewById<SwitchCompat>(R.id.swTrading).apply { isChecked = config.tradingEnabled }
        val swWithdraw = view.findViewById<SwitchCompat>(R.id.swWithdraw).apply { isChecked = config.withdrawEnabled }
        val swSwap = view.findViewById<SwitchCompat>(R.id.swSwap).apply { isChecked = config.swapEnabled }
        val swP2p = view.findViewById<SwitchCompat>(R.id.swP2p).apply { isChecked = config.p2pEnabled }
        val swStaking = view.findViewById<SwitchCompat>(R.id.swStaking).apply { isChecked = config.stakingEnabled }
        val swMinting = view.findViewById<SwitchCompat>(R.id.swMinting).apply { isChecked = config.mintingEnabled }
        val swKyc = view.findViewById<SwitchCompat>(R.id.swKyc).apply { isChecked = config.kycRequired }

        val etNotice = view.findViewById<EditText>(R.id.etAdminNotice).apply { setText(config.noticeText) }
        val etPrice = view.findViewById<EditText>(R.id.etAdminNvcPrice).apply { setText(config.nvcPriceUsd.toString()) }
        val etFee = view.findViewById<EditText>(R.id.etAdminFee).apply { setText(config.tradingFeePercent.toString()) }
        val etApy = view.findViewById<EditText>(R.id.etAdminApy).apply { setText(config.stakingApyPercent.toString()) }
        val etLimit = view.findViewById<EditText>(R.id.etAdminAnnualLimit).apply { setText(config.annualMintLimit.toString()) }
        val etEndYear = view.findViewById<EditText>(R.id.etAdminEndYear).apply { setText(config.mintEndYear.toString()) }

        AlertDialog.Builder(this)
            .setView(view)
            .setPositiveButton("সেভ করুন") { _, _ ->
                config.tradingEnabled = swTrading.isChecked
                config.withdrawEnabled = swWithdraw.isChecked
                config.swapEnabled = swSwap.isChecked
                config.p2pEnabled = swP2p.isChecked
                config.stakingEnabled = swStaking.isChecked
                config.mintingEnabled = swMinting.isChecked
                config.kycRequired = swKyc.isChecked
                config.noticeText = etNotice.text.toString()
                config.nvcPriceUsd = etPrice.text.toString().toDoubleOrNull() ?: config.nvcPriceUsd
                config.tradingFeePercent = etFee.text.toString().toDoubleOrNull() ?: config.tradingFeePercent
                config.stakingApyPercent = etApy.text.toString().toDoubleOrNull() ?: config.stakingApyPercent
                config.annualMintLimit = etLimit.text.toString().toLongOrNull() ?: config.annualMintLimit
                config.mintEndYear = etEndYear.text.toString().toIntOrNull() ?: config.mintEndYear
                coins[0].priceUsd = config.nvcPriceUsd
                refreshAllScreens()
                Toast.makeText(this, "সব অ্যাডমিন সেটিংস আপডেট হয়েছে!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun refreshAllScreens() {
        tvBrandTitle.text = config.brandTitle
        tvNoticeBar.text = config.noticeText

        findViewById<TextView>(R.id.tvTotalFiatLabel).text = "মোট ব্যালেন্স (${selectedFiat.code})"
        findViewById<TextView>(R.id.tvTotalBalance).text = formatFiat(totalPortfolioUsd())
        findViewById<TextView>(R.id.tvKycBadge).apply {
            text = if (kycVerified) "KYC: Verified (Demo)" else "KYC: Unverified"
            setTextColor(Color.parseColor(if (kycVerified) "#0ECB81" else "#F6465D"))
        }
        findViewById<TextView>(R.id.tvNvcPrice).text = "বর্তমান দাম: ${formatFiat(config.nvcPriceUsd)} ($${config.nvcPriceUsd})"
        findViewById<TextView>(R.id.tvNvcAnnualLimit).text = "বাৎসরিক লিমিট: ${String.format(Locale.US, "%,d", config.annualMintLimit)} NVC"
        findViewById<TextView>(R.id.tvNvcMintedYear).text = "এই বছর তৈরি হয়েছে: ${String.format(Locale.US, "%,d", config.mintedThisYear)} NVC"
        findViewById<TextView>(R.id.tvNvcEndYear).text = "কয়েন তৈরির সময়সীমা: ${config.mintEndYear} সাল পর্যন্ত"

        val llHome = findViewById<LinearLayout>(R.id.llHomeCoins)
        llHome.removeAllViews()
        for ((idx, c) in coins.take(4).withIndex()) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_coin_row, llHome, false)
            row.findViewById<TextView>(R.id.tvCoinIcon).apply {
                text = c.symbol.first().toString()
                background = makeBadge(c.colorHex)
            }
            row.findViewById<TextView>(R.id.tvCoinSymbol).text = "${c.symbol} / ${selectedFiat.code}"
            row.findViewById<TextView>(R.id.tvCoinName).text = c.name
            row.findViewById<TextView>(R.id.tvCoinPrice).text = formatFiat(c.priceUsd)
            row.findViewById<TextView>(R.id.tvCoinChange).apply {
                text = if (c.changePercent >= 0) "+${c.changePercent}%" else "${c.changePercent}%"
                setTextColor(Color.parseColor(if (c.changePercent >= 0) "#0ECB81" else "#F6465D"))
            }
            row.setOnClickListener {
                if (c.symbol != "USDT") selectedTradeCoinIndex = idx
                candleChart.setBasePrice(coins[selectedTradeCoinIndex].priceUsd)
                bottomNav.selectedItemId = R.id.nav_trade
            }
            llHome.addView(row)
        }

        renderMarketsList(findViewById<EditText>(R.id.etMarketSearch).text?.toString() ?: "")

        val activeCoin = coins[selectedTradeCoinIndex]
        findViewById<Button>(R.id.btnTradePairSwitch).text = "${activeCoin.symbol}/USDT ▾"
        findViewById<TextView>(R.id.tvTradeStatus).text = if (config.tradingEnabled) "Spot (Demo)" else "⚠️ বন্ধ"
        findViewById<TextView>(R.id.tvTradePairPrice).text = formatFiat(activeCoin.priceUsd)
        findViewById<TextView>(R.id.tvAvailableTradeBalance).text =
            "ব্যালেন্স: ${String.format(Locale.US, "%.2f", coins[1].balance)} USDT • ${String.format(Locale.US, "%.4f", activeCoin.balance)} ${activeCoin.symbol}"
        findViewById<TextView>(R.id.tvTradeFeeInfo).text = "ফি: ${config.tradingFeePercent}%"
        findViewById<Button>(R.id.btnExecuteTrade).text = if (isBuyMode) "Buy ${activeCoin.symbol}" else "Sell ${activeCoin.symbol}"
        updateTradeTotalPreview()
        renderOrderBook()
        renderOpenOrders()

        findViewById<TextView>(R.id.tvWalletTotal).text = "ওয়ালেট ব্যালেন্স: ${formatFiat(totalPortfolioUsd())}"
        findViewById<RecyclerView>(R.id.rvWalletAssets).adapter = CoinAdapter(coins, showBalance = true) {}
        findViewById<TextView>(R.id.tvTxHistory).text =
            if (txLog.isEmpty()) "সাম্প্রতিক লেনদেন: কোনো লেনদেন হয়নি"
            else "সাম্প্রতিক লেনদেন:\n" + txLog.take(3).joinToString("\n")
    }

    inner class CoinAdapter(
        private val list: List<CoinAsset>,
        private val showBalance: Boolean,
        private val onClick: (CoinAsset) -> Unit
    ) : RecyclerView.Adapter<CoinAdapter.VH>() {

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: TextView = v.findViewById(R.id.tvCoinIcon)
            val symbol: TextView = v.findViewById(R.id.tvCoinSymbol)
            val name: TextView = v.findViewById(R.id.tvCoinName)
            val price: TextView = v.findViewById(R.id.tvCoinPrice)
            val change: TextView = v.findViewById(R.id.tvCoinChange)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_coin_row, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val c = list[position]
            holder.icon.text = c.symbol.first().toString()
            holder.icon.background = makeBadge(c.colorHex)
            holder.symbol.text = c.symbol
            holder.name.text = if (showBalance) "${c.name} • ${String.format(Locale.US, "%.4f", c.balance)}" else c.name
            holder.price.text = if (showBalance) formatFiat(c.balance * c.priceUsd) else formatFiat(c.priceUsd)
            holder.change.text = if (c.changePercent >= 0) "+${c.changePercent}%" else "${c.changePercent}%"
            holder.change.setTextColor(Color.parseColor(if (c.changePercent >= 0) "#0ECB81" else "#F6465D"))
            holder.itemView.setOnClickListener { onClick(c) }
        }

        override fun getItemCount() = list.size
    }
}
