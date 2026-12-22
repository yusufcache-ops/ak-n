package com.lexi.akin

/**
 * Hikâye: baştan sona izlenen bir film. Sürgün komutan Baran ile surlarda kalan komutan Asena'nın hikâyesi.
 * Film sahnelerden oluşur: her sahne tek bir resim, altında sırayla beliren satırlar, sahnenin havası (yağmur, kül...)
 * ve çalan müzik. Resmi olmayan sahne perde başlığıdır (siyah üstünde yazı).
 */
object Story {
    // Sahnenin havası
    const val FX_NONE = 0
    const val FX_ASH = 1
    const val FX_RAIN = 2
    const val FX_EMBER = 3
    const val FX_GREEN = 4
    const val FX_SNOW = 5
    const val FX_DUST = 6
    const val FX_STORM = 7

    // Müzik: ağıt (sevgi ve yas), lanet (korku ve savaş), son (veda ve gün doğumu)
    const val LAMENT = 0
    const val CURSE = 1
    const val FINALE = 2

    class Slide(
        val image: Int,
        val lines: Array<String>,
        val fx: Int = FX_NONE,
        val music: Int = LAMENT,
        val title: String = "",
        val sub: String = "",
    )

    private fun card(sub: String, title: String, music: Int) = Slide(0, emptyArray(), music = music, title = title, sub = sub)
    private fun s(image: Int, fx: Int, music: Int, vararg lines: String) = Slide(image, arrayOf(*lines), fx, music)

    val film: Array<Slide> = arrayOf(
        // ------------------------------------------------------------ I
        card("BİRİNCİ PERDE", "ESKİ GÜNLER", LAMENT),
        s(R.drawable.sahne_cocuk, FX_DUST, LAMENT,
            "Aynı köyde doğdular. Aynı tepede, tahta kılıçlarla büyüdüler.",
            "Asena hep kazanırdı."),
        s(R.drawable.sahne_ordu, FX_DUST, LAMENT,
            "On altısında orduya yazıldılar. Yan yana."),
        s(R.drawable.sahne_sirt, FX_RAIN, LAMENT,
            "Yıllarca sırt sırta savaştılar.",
            "Biri düşse öbürü kaldırdı."),
        s(R.drawable.sahne_surlar, FX_DUST, LAMENT,
            "Sonunda krallığın iki komutanı oldular: Baran ve Asena."),
        s(R.drawable.sahne_ates, FX_EMBER, LAMENT,
            "Savaş bitince köye dönecek, tepeye bir ev yapacaklardı.",
            "Asena pencereyi doğuya isterdi. Güneşi görmek için."),
        s(R.drawable.sahne_serit, FX_DUST, LAMENT,
            "Bir sabah pelerininden bir şerit kesip Baran'ın kılıcına bağladı.",
            "\"Kaybolursan seni bununla bulurum.\""),

        // ------------------------------------------------------------ II
        card("İKİNCİ PERDE", "LANET", CURSE),
        s(R.drawable.sahne_kral, FX_NONE, CURSE,
            "Kral yaşlandı.",
            "Ve ölümden korktu."),
        s(R.drawable.sahne_yabanci, FX_GREEN, CURSE,
            "Bir gece saraya bir yabancı geldi. Elinde bir kitap vardı.",
            "\"Ölüm sana dokunamayacak\" dedi. \"Bedelini halkın öder.\""),
        s(R.drawable.sahne_taht, FX_GREEN, CURSE,
            "Baran karşı çıktı. Tek başına.",
            "\"Bu bir kurtuluş değil kralım. Bu bir lanet.\""),
        s(R.drawable.sahne_surgun, FX_ASH, CURSE,
            "Kral onu hain ilan etti.",
            "Rütbesini söktürdü, sürgüne yolladı."),
        s(R.drawable.sahne_gece, FX_NONE, LAMENT,
            "Son gece Baran yalvardı: \"Benimle gel.\"",
            "Asena başını iki yana salladı.",
            "\"Halkı surların ardında bırakamam.\""),
        s(R.drawable.sahne_veda, FX_ASH, LAMENT,
            "\"Bitince beni bul\" dedi.",
            "Baran arkasına bir kez baktı. Bir daha bakamadı."),

        // ------------------------------------------------------------ III
        card("ÜÇÜNCÜ PERDE", "DÜŞÜŞ", CURSE),
        s(R.drawable.sahne_ayin, FX_GREEN, CURSE,
            "Kral ayini bir kış gecesi yaptı."),
        s(R.drawable.sahne_dalga, FX_GREEN, CURSE,
            "Lanet tuttu. Kral ölmedi.",
            "Krallık öldü."),
        s(R.drawable.sahne_lanet, FX_GREEN, CURSE,
            "Sonra ölüler kalktı."),
        s(R.drawable.sahne_komuta, FX_ASH, CURSE,
            "Surlarda bir tek Asena kaldı.",
            "Yaşayan kim varsa kaleye topladı."),
        s(R.drawable.sahne_sursavas, FX_STORM, CURSE,
            "Kırk gün dayandı.",
            "Her gece biraz daha azaldılar."),
        s(R.drawable.sahne_yazi, FX_NONE, LAMENT,
            "Her gece Baran'a bir mektup yazdı. Hiçbirini gönderemedi.",
            "Son gece yalnızca tek kelime yazdı ve bir güvercine bağladı:",
            "\"Gelme.\""),
        s(R.drawable.sahne_kapi, FX_EMBER, CURSE,
            "Kapı kırıldığında tek başınaydı.",
            "Geri çekilmedi."),
        s(R.drawable.sahne_dirilis, FX_GREEN, CURSE,
            "Kral, en iyi komutanını toprağa bırakmadı."),

        // ------------------------------------------------------------ IV
        card("DÖRDÜNCÜ PERDE", "DÖNÜŞ", LAMENT),
        s(R.drawable.sahne_kar, FX_SNOW, LAMENT,
            "Baran yıllarca uzak diyarlarda yaşadı.",
            "Her gece doğuya baktı."),
        s(R.drawable.sahne_mektup, FX_ASH, LAMENT,
            "Bir akşam yorgun bir güvercin omzuna kondu.",
            "Asena'nın yazısıydı. Tek kelime: \"Gelme.\"",
            "Baran yola çıktı."),
        s(R.drawable.sahne_orman, FX_ASH, LAMENT,
            "Sınır ormanı ölülerle doluydu.",
            "Zırhlarını tanıdı. Kendi askerleriydi."),
        s(R.drawable.sahne_koy, FX_ASH, LAMENT,
            "Ormanın ardında köyleri vardı.",
            "Dumanı hâlâ tütüyordu."),
        s(R.drawable.sahne_ev, FX_ASH, LAMENT,
            "Tepede yarım kalmış bir ev buldu.",
            "Penceresi doğuya bakıyordu.",
            "Asena başlamıştı."),
        s(R.drawable.sahne_mezarlik, FX_RAIN, LAMENT,
            "Mezarlıkta askerlerinin adlarını tek tek okudu."),
        s(R.drawable.sahne_bosmezar, FX_RAIN, LAMENT,
            "Asena'nın adı hiçbir taşta yoktu.",
            "Umut bazen yastan ağır gelir."),
        s(R.drawable.sahne_kale, FX_STORM, CURSE,
            "Kaleye vardığında kapı açıktı.",
            "Onu bekliyorlardı."),

        // ------------------------------------------------------------ V
        card("BEŞİNCİ PERDE", "YÜZLEŞME", CURSE),
        s(R.drawable.sahne_avlu, FX_GREEN, CURSE,
            "Avluda ölüler saf tutmuş bekliyordu.",
            "Hiçbiri kıpırdamadı."),
        s(R.drawable.sahne_sovalye, FX_GREEN, CURSE,
            "Taht kapısında bir şövalye duruyordu.",
            "Kralın muhafızı."),
        s(R.drawable.sahne_duello, FX_EMBER, CURSE,
            "Dövüştüler.",
            "Şövalye onun her hamlesini önceden biliyordu."),
        s(R.drawable.sahne_diz, FX_EMBER, CURSE,
            "Baran diz çöktüğünde kılıç başının üstünde durdu.",
            "İnmedi."),
        s(R.drawable.sahne_migfer, FX_GREEN, LAMENT,
            "Miğfer düştü.",
            "Asena."),
        s(R.drawable.sahne_taniyis, FX_GREEN, LAMENT,
            "Gözleri, kılıcındaki kırmızı şeride takıldı.",
            "\"Gelme demiştim\" dedi. Sesi çok uzaktan geliyordu."),
        s(R.drawable.sahne_yol, FX_GREEN, LAMENT,
            "Lanet ona \"öldür\" diyordu.",
            "O, kılıcıyla taht kapısını gösterdi.",
            "\"Bitir. Ben kendimi tutarım.\""),

        // ------------------------------------------------------------ VI
        card("ALTINCI PERDE", "SON", CURSE),
        s(R.drawable.sahne_kralson, FX_GREEN, CURSE,
            "Kral tahtında oturuyordu.",
            "Yüz yıl daha oturacak gibi."),
        s(R.drawable.sahne_kitap, FX_GREEN, CURSE,
            "Baran krala vurmadı.",
            "Kitaba vurdu."),
        s(R.drawable.sahne_cozulme, FX_DUST, FINALE,
            "Lanet çözüldü.",
            "Ölüler birer birer yere uzandı. Sonunda dinlenebildiler."),
        s(R.drawable.sahne_kucak, FX_DUST, FINALE,
            "Asena'yı merdivenlerde buldu. Gözleri yine kendi gözleriydi.",
            "Ama lanet çözülünce, onu ayakta tutan şey de çözülmüştü."),
        s(R.drawable.sahne_sonsoz, FX_DUST, FINALE,
            "\"Güneş doğuyor mu?\" diye sordu.",
            "\"Doğuyor.\"",
            "\"Pencereyi doğuya yap.\""),
        s(R.drawable.sahne_gundogumu, FX_DUST, FINALE,
            "Güneş doğdu.",
            "Surlarda bu kez tek kişi vardı."),
        s(R.drawable.sahne_tepe, FX_DUST, FINALE,
            "Baran evi bitirdi.",
            "Penceresi doğuya bakıyor."),
        s(R.drawable.menu_bg, FX_EMBER, FINALE,
            "Bazı geceler hâlâ ateşin başında oturur.",
            "Yanında bir kişilik yer bırakır."),
        card("", "SON", FINALE),
    )
}
