/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.nip99Classifieds

/**
 * The categories the listing form offers. A listing carries [tag] as its `t`: one lower-case
 * English word whatever language the seller reads, so buyers in every language find it, and the
 * screens show it by a localized label.
 *
 * Listings written before that carry the seller's localized label itself ("Vêtements"); [of] still
 * maps those back, so editing one shows its category and saves the stable tag.
 */
enum class MarketCategory(
    val tag: String,
    /** The labels older versions wrote as the tag, lower-case, separated by `|`. */
    private val oldLabels: String,
) {
    CLOTHING(
        "clothing",
        "ملابس|পোশাক|oblečení|kleidung|ρούχα|vestaĵo|ropa|پوشاک|vaatetus|vêtements|वस्त्र|ruházat|pakaian|abbigliamento" +
            "|衣類|의류|apģērbs|kleding|odzież|roupas|одежда|oblačila|odjeća|kläder|mavazi|ஆடைகள்|เสื้อผ้า|giyim|одяг" +
            "|kiyim-kechak|quần áo|服装",
    ),
    ACCESSORIES(
        "accessories",
        "اكسسوارات|আনুষাঙ্গিক|příslušenství|accessoires|αξεσουάρ|akcesoraĵoj|accesorios|لوازم جانبی|asusteet|आभूषण" +
            "|tartozékok|aksesori|accessori|アクセサリー|액세서리|piederumi|akcesoria|acessórios|аксессуары|pripomočki|dodaci" +
            "|tillbehör|vifaa vya ziada|துணைக்கருவிகள்|อุปกรณ์เสริม|aksesuar|аксесуари|aksessuarlar|phụ kiện|配件",
    ),
    ELECTRONICS(
        "electronics",
        "إلكترونيات|ইলেকট্রনিক্স|elektronika|elektronik|ηλεκτρονικά|elektroniko|artículos electrónicos|الکترونیکی" +
            "|elektroniikka|électronique|विद्युत्कणयन्त्र|elettronica|電子機器|전자제품|elektronica|eletrônicos|электроника" +
            "|vifaa vya umeme|மின்னணுவியல்|เครื่องใช้ไฟฟ้า|електроніка|điện tử|電子|电子",
    ),
    FURNITURE(
        "furniture",
        "أثاث|আসবাবপত্র|nábytek|möbel|έπιπλα|mebloj|muebles|مبلمان|huonekalut|mobilier|पीठशय्यादि|bútor|furnitur|mobili" +
            "|家具|가구|mēbeles|meubels|meble|móveis|мебель|pohištvo|nameštaj|möbler|samani|தளபாடங்கள்|เฟอร์นิเจอร์|mobilya" +
            "|меблі|mebel|nội thất",
    ),
    COLLECTIBLES(
        "collectibles",
        "مقتنيات|সংগ্রহযোগ্য বস্তু|sběratelské předměty|sammlerstücke|συλλεκτικά|kolektindaĵoj|objetos de colección" +
            "|یادگاری|keräilyesineet|articles de collection|संग्रहार्थ|gyűjtemények|kolektibel|oggetti da collezione" +
            "|コレクターアイテム|수집품|kolekcionējamie priekšmeti|verzamelobjecten|kolekcjonerstwo|colecionáveis|коллекционные предметы" +
            "|коллекции|zbirateljstvo|kolekcionarski predmeti|samlarobjekt|vitu vya kukusanya|சேகரிப்பு பொருட்கள்|ของสะสม" +
            "|koleksiyon|колекційні елементи|kolleksiya buyumlari|đồ sưu tầm|收藏",
    ),
    BOOKS(
        "books",
        "كتب|বই|knihy|bücher|βιβλία|libroj|libros|کتاب|kirjat|livres|पुस्तकें|könyvek|buku|libri|書籍|도서|grāmatas|boeken" +
            "|książki|livros|книги|knjige|böcker|vitabu|புத்தகங்கள்|หนังสือ|kitaplar|kitoblar|sách|书籍",
    ),
    PETS(
        "pets",
        "حيوانات أليفة|পোষা প্রাণী|domácí zvířata|haustiere|κατοικίδια|hejmbestabloj|mascotas|حیوانات خانگی|lemmikit" +
            "|animaux de compagnie|पालतू जीव|háziállatok|hewan peliharaan|animali domestici|ペット|반려동물|mājdzīvnieki|huisdieren" +
            "|zwierzęta domowe|animais de estimação|животные|питомцы|živali|kućni ljubimci|husdjur|wanyama wa kipenzi" +
            "|செல்லப்பிராணிகள்|สัตว์เลี้ยง|evcil hayvanlar|домашні тварини|uy hayvonlari|thú cưng|寵物|宠物",
    ),
    SPORTS(
        "sports",
        "الرياضة|খেলাধুলা|sportovní|sport|αθλητισμός|sporto|deportes|ورزش|urheilu|खेल|olahraga|スポーツ|스포츠|sporty|esportes" +
            "|спорт|šport|michezo|விளையாட்டு|กีฬา|spor|thể thao|運動|运动",
    ),
    FITNESS(
        "fitness",
        "اللياقة البدنية|ফিটনেস|γυμναστική|kondiĉtrejnado|acondicionamiento físico|تناسب اندام|kuntoilu|स्वास्थ्य" +
            "|egészség / fitnesz|kebugaran|フィットネス|피트니스|bem-estar|фитнес|fitnes|träning|afya na mazoezi|உடற்பயிற்சி|ฟิตเนส" +
            "|фітнес|thể dục|健身",
    ),
    ART(
        "art",
        "فن|শিল্পকলা|umění|kunst|τέχνη|arto|arte|هنر|taide|कला|művészet|seni|アート|예술|māksla|sztuka|искусство|umetnost" +
            "|konst|sanaa|கலை|ศิลปะ|sanat|мистецтво|san'at|nghệ thuật|藝術|艺术",
    ),
    CRAFTS(
        "crafts",
        "الحرف|কারুশিল্প|vyrobí|handwerk|χειροτεχνίες|artizanaĵo|artesanías|دست سازه|käsityöt|artisanat|क्रिया|kézműves" +
            "|kerajinan|artigianato|クラフト|공예|rokdarbi|ambachten|rzemiosło|artesanato|рукоделие|ремесло|rokodelstvo" +
            "|ručni radovi|hantverk|ufundi|கைவினை|งานฝีมือ|el sanatları|ремесла|hunarmandchilik|thủ công|工藝|工艺",
    ),
    HOME(
        "home",
        "الصفحة الرئيسية|নীড়|domovský|zuhause|σπίτι|hejmo|hogar|خانه|koti|accueil|घर|háztartás|rumah|casa|ホーム|가정용품|mājai" +
            "|huis & tuin|agd|дом|dom|hem|nyumbani|வீடு|บ้าน|ev|дім|uy|gia dụng|住家|家中",
    ),
    OFFICE(
        "office",
        "المكتب|দপ্তর|kancelář|büro|γραφείο|oficejo|oficina|اداره|toimisto|bureau|कार्यालय|irodaszer|kantor|ufficio|オフィス" +
            "|사무용품|birojs|kantoor|biuro|escritório|офис|pisarna|kancelarija|kontor|ofisi|அலுவலகம்|สำนักงาน|ofis|офіс" +
            "|văn phòng|辦公|办公",
    ),
    FOOD(
        "food",
        "طعام|খাদ্য|potraviny|lebensmittel|τρόφιμα|manĝaĵo|comida|خوراکی|ruoka|nourriture|आहार|étel|makanan|cibo|食品|식품" +
            "|ēdiens|eten|żywność|alimentos|еда|hrana|mat|chakula|உணவு|อาหาร|yiyecek|їжа|oziq-ovqat|thực phẩm",
    ),
    MISC(
        "misc",
        "متنوع|বিবিধ|různé|verschiedenes|διάφορα|diversaĵoj|varios|گوناگون|sekalaiset|divers|विभिन्न|vegyes|lain-lain" +
            "|varie|その他雑多|기타|dažādi|overig|różne|diversos|разное|razno|diverse|mchanganyiko|இதர|เบ็ดเตล็ด|çeşitli|різне" +
            "|turli xil|linh tinh|雜項|杂项|miscellaneous",
    ),
    OTHER(
        "other",
        "أخرى|অন্যান্য|ostatní|sonstiges|άλλο|alia|otros|سایر|muu|autres|अन्य|egyéb|lainnya|altro|その他|cits|anders|inne" +
            "|outros|другое|drugo|ostalo|annat|nyingine|மற்றவை|อื่นๆ|diğer|інше|boshqa|khác|其它",
    ),
    ;

    /**
     * What to ask relays for: they compare `t` letter by letter, so the tag, the way another app
     * writes it ("Electronics") and what older versions wrote.
     */
    val relayTags: List<String> get() = listOf(tag, tag.replaceFirstChar { it.uppercaseChar() }) + oldLabels.split('|')

    companion object {
        private val byTag: Map<String, MarketCategory> =
            buildMap {
                MarketCategory.entries.forEach { category -> category.oldLabels.split('|').forEach { put(it, category) } }
                MarketCategory.entries.forEach { put(it.tag, it) }
            }

        /** The category [tag] names, in any case and in any language the form was ever shown in. */
        fun of(tag: String): MarketCategory? = byTag[tag.trim().lowercase()]
    }
}
