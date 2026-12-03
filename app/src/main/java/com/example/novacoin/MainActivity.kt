package com.example.novacoin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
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
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private var config = ExchangeAdminConfig()
    private var isBuyMode = true
    private var txLog = mutableListOf<String>()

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

        refreshAllScreens()
        fetchLiveMarketPrices()
    }

    // আসল মার্কেট থেকে BTC, ETH, BNB, SOL-এর লাইভ দাম আনা
    private fun fetchLiveMarketPrices() {
        Thread {
            try {
                val url = URL("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum,binancecoin,solana&vs_currencies=usd&include_24hr_change=true")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val response = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(response)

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
                    if (!isFinishing && !isDestroyed) refreshAllScreens()
                }
            } catch (_: Exception) {
                // অফলাইনে থাকলে ডেমো দামই দেখাবে
            }
        }.start()
    }

    private fun formatFiat(usdAmount: Double): String {
        val converted = usdAmount * selectedFiat.ratePerUsd
        return String.format(Locale.US, "%s %,.2f", selectedFiat.symbol, converted)
    }

    private fun totalPortfolioUsd(): Double = coins.sumOf { it.balance * it.priceUsd }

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
        findViewById<Button>(R.id.btnQuickDeposit).setOnClickListener { doDemoDeposit() }
        findViewById<Button>(R.id.btnQuickWithdraw).setOnClickListener {
            if (!config.withdrawEnabled) Toast.makeText(this, "অ্যাডমিন থেকে উইথড্র বন্ধ আছে!", Toast.LENGTH_SHORT).show()
            else doDemoSend("উইথড্র")
        }
        findViewById<Button>(R.id.btnQuickSwap).setOnClickListener {
            if (!config.swapEnabled) Toast.makeText(this, "অ্যাডমিন থেকে সোয়াপ বন্ধ আছে!", Toast.LENGTH_SHORT).show()
            else doDemoSwap()
        }
        findViewById<Button>(R.id.btnQuickP2p).setOnClickListener {
            if (!config.p2pEnabled) Toast.makeText(this, "অ্যাডমিন থেকে P2P বন্ধ আছে!", Toast.LENGTH_SHORT).show()
            else Toast.makeText(this, "P2P মার্কেট চালু আছে (${selectedFiat.code} মোড)", Toast.LENGTH_SHORT).show()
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
            Toast.makeText(this, "${coin.symbol} দাম: ${formatFiat(coin.priceUsd)}", Toast.LENGTH_SHORT).show()
            bottomNav.selectedItemId = R.id.nav_trade
        }
    }

    private fun setupTradeTab() {
        val btnBuy = findViewById<Button>(R.id.btnBuyMode)
        val btnSell = findViewById<Button>(R.id.btnSellMode)
        val etAmt = findViewById<EditText>(R.id.etTradeAmount)
        val btnExec = findViewById<Button>(R.id.btnExecuteTrade)

        fun updateModeUI() {
            btnBuy.backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (isBuyMode) "#0ECB81" else "#2B3139"))
            btnBuy.setTextColor(Color.parseColor(if (isBuyMode) "#0B0E11" else "#EAECEF"))
            btnSell.backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (!isBuyMode) "#F6465D" else "#2B3139"))
            btnSell.setTextColor(Color.parseColor(if (!isBuyMode) "#FFFFFF" else "#EAECEF"))
            btnExec.backgroundTintList = ColorStateList.valueOf(Color.parseColor(if (isBuyMode) "#0ECB81" else "#F6465D"))
            btnExec.setTextColor(Color.parseColor(if (isBuyMode) "#0B0E11" else "#FFFFFF"))
            btnExec.text = if (isBuyMode) "NVC কিনুন (Buy)" else "NVC বিক্রি করুন (Sell)"
            updateTradeTotalPreview()
        }

        btnBuy.setOnClickListener { isBuyMode = true; updateModeUI() }
        btnSell.setOnClickListener { isBuyMode = false; updateModeUI() }
        etAmt.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = updateTradeTotalPreview()
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        btnExec.setOnClickListener {
            if (!config.tradingEnabled) {
                Toast.makeText(this, "অ্যাডমিন থেকে ট্রেডিং বন্ধ করা আছে!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val nvcAmount = etAmt.text.toString().toDoubleOrNull() ?: 0.0
            if (nvcAmount <= 0) {
                Toast.makeText(this, "সঠিক পরিমাণ লিখুন", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val costUsd = nvcAmount * config.nvcPriceUsd
            val feeUsd = costUsd * (config.tradingFeePercent / 100.0)
            val nvc = coins[0]
            val usdt = coins[1]

            if (isBuyMode) {
                if (usdt.balance >= costUsd + feeUsd) {
                    usdt.balance -= (costUsd + feeUsd)
                    nvc.balance += nvcAmount
                    txLog.add(0, "Buy: +$nvcAmount NVC (${formatFiat(costUsd)})")
                    etAmt.text.clear()
                    refreshAllScreens()
                    Toast.makeText(this, "$nvcAmount NVC কেনা সম্পন্ন!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "পর্যাপ্ত USDT ব্যালেন্স নেই!", Toast.LENGTH_SHORT).show()
                }
            } else {
                if (nvc.balance >= nvcAmount) {
                    nvc.balance -= nvcAmount
                    usdt.balance += (costUsd - feeUsd)
                    txLog.add(0, "Sell: -$nvcAmount NVC (${formatFiat(costUsd)})")
                    etAmt.text.clear()
                    refreshAllScreens()
                    Toast.makeText(this, "$nvcAmount NVC বিক্রি সম্পন্ন!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "পর্যাপ্ত NVC ব্যালেন্স নেই!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun updateTradeTotalPreview() {
        val etAmt = findViewById<EditText>(R.id.etTradeAmount)
        val nvcAmount = etAmt.text.toString().toDoubleOrNull() ?: 0.0
        val usdVal = nvcAmount * config.nvcPriceUsd
        findViewById<TextView>(R.id.tvTradeTotal).text = "মোট মূল্য: ${formatFiat(usdVal)} ($${String.format(Locale.US, "%.2f", usdVal)})"
    }

    private fun setupWalletTab() {
        findViewById<RecyclerView>(R.id.rvWalletAssets).layoutManager = LinearLayoutManager(this)
        findViewById<Button>(R.id.btnCopyAddress).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Address", "0xNVC9482DEMO7719F18A"))
            Toast.makeText(this, "ওয়ালেট অ্যাড্রেস কপি হয়েছে!", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnDemoDeposit).setOnClickListener { doDemoDeposit() }
        findViewById<Button>(R.id.btnDemoSend).setOnClickListener {
            if (!config.withdrawEnabled) Toast.makeText(this, "অ্যাডমিন থেকে সেন্ড/উইথড্র বন্ধ আছে!", Toast.LENGTH_SHORT).show()
            else doDemoSend("সেন্ড")
        }
    }

    private fun doDemoDeposit() {
        coins[1].balance += 500.0
        txLog.add(0, "Deposit: +500 USDT (Demo)")
        refreshAllScreens()
        Toast.makeText(this, "+500 USDT ডেমো ডিপোজিট যুক্ত হয়েছে!", Toast.LENGTH_SHORT).show()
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

    private fun doDemoSwap() {
        if (coins[1].balance >= 100.0) {
            val receivedNvc = 100.0 / config.nvcPriceUsd
            coins[1].balance -= 100.0
            coins[0].balance += receivedNvc
            txLog.add(0, "Swap: 100 USDT -> ${String.format(Locale.US, "%.2f", receivedNvc)} NVC")
            refreshAllScreens()
            Toast.makeText(this, "100 USDT থেকে NVC সোয়াপ হয়েছে!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "সোয়াপের জন্য অন্তত 100 USDT প্রয়োজন", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAdminControlDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_admin_control, null)
        val swTrading = view.findViewById<SwitchCompat>(R.id.swTrading).apply { isChecked = config.tradingEnabled }
        val swWithdraw = view.findViewById<SwitchCompat>(R.id.swWithdraw).apply { isChecked = config.withdrawEnabled }
        val swSwap = view.findViewById<SwitchCompat>(R.id.swSwap).apply { isChecked = config.swapEnabled }
        val swP2p = view.findViewById<SwitchCompat>(R.id.swP2p).apply { isChecked = config.p2pEnabled }
        val swMinting = view.findViewById<SwitchCompat>(R.id.swMinting).apply { isChecked = config.mintingEnabled }

        val etNotice = view.findViewById<EditText>(R.id.etAdminNotice).apply { setText(config.noticeText) }
        val etPrice = view.findViewById<EditText>(R.id.etAdminNvcPrice).apply { setText(config.nvcPriceUsd.toString()) }
        val etFee = view.findViewById<EditText>(R.id.etAdminFee).apply { setText(config.tradingFeePercent.toString()) }
        val etLimit = view.findViewById<EditText>(R.id.etAdminAnnualLimit).apply { setText(config.annualMintLimit.toString()) }
        val etEndYear = view.findViewById<EditText>(R.id.etAdminEndYear).apply { setText(config.mintEndYear.toString()) }

        AlertDialog.Builder(this)
            .setView(view)
            .setPositiveButton("সেভ করুন") { _, _ ->
                config.tradingEnabled = swTrading.isChecked
                config.withdrawEnabled = swWithdraw.isChecked
                config.swapEnabled = swSwap.isChecked
                config.p2pEnabled = swP2p.isChecked
                config.mintingEnabled = swMinting.isChecked
                config.noticeText = etNotice.text.toString()
                config.nvcPriceUsd = etPrice.text.toString().toDoubleOrNull() ?: config.nvcPriceUsd
                config.tradingFeePercent = etFee.text.toString().toDoubleOrNull() ?: config.tradingFeePercent
                config.annualMintLimit = etLimit.text.toString().toLongOrNull() ?: config.annualMintLimit
                config.mintEndYear = etEndYear.text.toString().toIntOrNull() ?: config.mintEndYear
                coins[0].priceUsd = config.nvcPriceUsd
                refreshAllScreens()
                Toast.makeText(this, "অ্যাডমিন সেটিংস আপডেট হয়েছে!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("বাতিল", null)
            .show()
    }

    private fun refreshAllScreens() {
        tvBrandTitle.text = config.brandTitle
        tvNoticeBar.text = config.noticeText

        findViewById<TextView>(R.id.tvTotalFiatLabel).text = "মোট পোর্টফোলিও ব্যালেন্স (${selectedFiat.code})"
        findViewById<TextView>(R.id.tvTotalBalance).text = formatFiat(totalPortfolioUsd())
        findViewById<TextView>(R.id.tvNvcPrice).text = "বর্তমান দাম: ${formatFiat(config.nvcPriceUsd)} ($${config.nvcPriceUsd})"
        findViewById<TextView>(R.id.tvNvcAnnualLimit).text = "বাৎসরিক লিমিট: ${String.format(Locale.US, "%,d", config.annualMintLimit)} NVC"
        findViewById<TextView>(R.id.tvNvcMintedYear).text = "এই বছর তৈরি হয়েছে: ${String.format(Locale.US, "%,d", config.mintedThisYear)} NVC"
        findViewById<TextView>(R.id.tvNvcEndYear).text = "কয়েন তৈরির সময়সীমা: ${config.mintEndYear} সাল পর্যন্ত"

        val llHome = findViewById<LinearLayout>(R.id.llHomeCoins)
        llHome.removeAllViews()
        for (c in coins.take(4)) {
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
            row.setOnClickListener { bottomNav.selectedItemId = R.id.nav_trade }
            llHome.addView(row)
        }

        renderMarketsList(findViewById<EditText>(R.id.etMarketSearch).text?.toString() ?: "")

        findViewById<TextView>(R.id.tvTradeStatus).text =
            if (config.tradingEnabled) "NVC / USDT স্পট ট্রেডিং (চালু)" else "⚠️ ট্রেডিং অ্যাডমিন থেকে বন্ধ আছে"
        findViewById<TextView>(R.id.tvTradePairPrice).text = "1 NVC = ${formatFiat(config.nvcPriceUsd)}"
        findViewById<TextView>(R.id.tvAvailableTradeBalance).text =
            "ব্যালেন্স: ${String.format(Locale.US, "%.2f", coins[1].balance)} USDT • ${String.format(Locale.US, "%.2f", coins[0].balance)} NVC"
        findViewById<TextView>(R.id.tvTradeFeeInfo).text = "অ্যাডমিন ফি: ${config.tradingFeePercent}%"
        updateTradeTotalPreview()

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
