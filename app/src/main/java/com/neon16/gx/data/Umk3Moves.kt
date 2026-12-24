package com.neon16.gx.data

/**
 * Full Ultimate Mortal Kombat 3 move lists (SNES / Genesis), commands written for a fighter
 * facing right. Notation: see [MkLayout.parse]. "[BL" = start holding Block, "]BL" = let go,
 * "LK~3000" = hold LK for 3 seconds, "B+HK" = together.
 * Sources: MKKomplete UMK3 SNES list (specials & finishers) and the UMK3 kombo lists.
 */
object Umk3Presets {
    enum class Cat(val label: String, val holdMs: Int, val gapMs: Int) {
        SPECIAL("حركات خاصة", 50, 34),
        KOMBO("كومبو", 50, 84),          // chained hits: about 7 presses a second
        FATALITY("فتلاتي", 50, 34),
        BRUTALITY("بروتالتي", 50, 117),  // 11 hits: too fast and the game drops it
        STAGE("فتلاتي المرحلة", 50, 34),
        BABALITY("بيبالتي", 50, 34),
        FRIENDSHIP("فريندشب", 50, 34),
        MORPH("تحوّل", 50, 34),
    }

    class Move(val name: String, val cmd: String, val note: String, val cat: Cat)
    class Fighter(val name: String, val moves: List<Move>)

    private class B(val name: String) {
        val moves = mutableListOf<Move>()
        private var kombo = 0
        fun sp(name: String, cmd: String, note: String = "") { moves += Move(name, cmd, note, Cat.SPECIAL) }
        fun k(cmd: String, dmg: String) { kombo++; moves += Move("كومبو $kombo ($dmg)", cmd, "قريب من الخصم", Cat.KOMBO) }
        fun fat(n: Int, name: String, cmd: String, dist: String) { moves += Move("فتلاتي $n $name".trim(), cmd, dist, Cat.FATALITY) }
        fun bru(cmd: String) { moves += Move("بروتالتي", cmd, CLOSE, Cat.BRUTALITY) }
        fun stage(cmd: String, note: String = CLOSE) { moves += Move("فتلاتي المرحلة", cmd, "$note • بمرحلة الجسر/المترو/البرج", Cat.STAGE) }
        fun baby(cmd: String, note: String = ANY) { moves += Move("بيبالتي", cmd, "$note • بدون بلوك بالجولة الأخيرة", Cat.BABALITY) }
        fun friend(name: String, cmd: String, dist: String) { moves += Move("فريندشب $name".trim(), cmd, "$dist • بدون بلوك بالجولة الأخيرة", Cat.FRIENDSHIP) }
        fun morph(name: String, cmd: String, note: String = "") { moves += Move("تحوّل $name", cmd, note, Cat.MORPH) }
        fun build() = Fighter(name, moves.toList())
    }

    private const val CLOSE = "قريب"
    private const val SWEEP = "مدى الكنسة"
    private const val OUT_SWEEP = "خارج مدى الكنسة"
    private const val HALF = "نص الشاشة"
    private const val FAR = "نص/كل الشاشة"
    private const val FULL = "كل الشاشة"
    private const val ANY = "أي مكان"

    private fun f(name: String, body: B.() -> Unit) = B(name).apply(body).build()

    val fighters: List<Fighter> = listOf(
        f("Scorpion") {
            sp("رمح", "B B LP")
            sp("انتقال وضربة", "D B HP", "وبالهواء")
            k("HP HP HK B+HK", "24%"); k("HK HK LK LK", "23%"); k("HP HP U+LP", "18%")
            fat(1, "Toasty", "[BL D D U ]BL HK", HALF)
            fat(2, "", "[BL F F D U ]BL RN", CLOSE)
            bru("HP HP BL HK HK LK HK HP HP LP HP")
            stage("[BL F U U ]BL LP")
            baby("D B B F HP")
            friend("", "B F F B LK", CLOSE)
        },
        f("Sub-Zero") {
            sp("تجميد", "D F LP")
            sp("زحلقة", "B+LP+LK+BL")
            sp("نسخة ثلج", "D B LP", "وبالهواء")
            sp("مطر ثلج", "D F HP")
            sp("مطر ثلج قدام", "D F B HP")
            sp("مطر ثلج ورا", "D B F HP")
            k("HP HP LK HK B+HK", "26%"); k("HP HP B+HK", "18%"); k("HK HK B+HK", "19%")
            k("HP HP LP B+LK B+HK B+HK", "23%"); k("HP HP LP B+HK", "22%")
            fat(1, "", "BL BL RN BL RN", CLOSE)
            fat(2, "Frosty", "B B D B RN", OUT_SWEEP)
            bru("HP LK HK LP HP HK HK HP HP LP HP")
            stage("B D F F HK")
            baby("D B B HK")
            friend("", "LK RN RN U", ANY)
        },
        f("Classic Sub-Zero") {
            sp("تجميد", "D F LP")
            sp("زحلقة", "B+LP+LK+BL")
            sp("تجميد أرضي", "D B LK")
            k("HP HP LK B+HK F+LK", "26%"); k("LK B+HK F+LK", "19%"); k("HP HP D+LP D+HP", "22%")
            fat(1, "", "D D D F HP", CLOSE)
            bru("HP LP HP BL LK LK HK HK LP HP LP")
            stage("F D F F HP")
        },
        f("Kano") {
            sp("رمي سكين", "D B HP")
            sp("كرة مدفع", "LK~3000")
            sp("ضربة سكين", "D F HP")
            sp("خنقة", "D F LP")
            sp("كرة مدفع لفوق", "F D F HK")
            k("HK LP", "15%"); k("HK D+LP D+HP", "19%"); k("HK HK LK B+HK", "23%")
            k("HP HP B+LP", "18%"); k("HP HP D+LP D+HP", "22%"); k("HP HP HK LK B+HK", "26%")
            fat(1, "", "[LP F D D F ]LP", CLOSE)
            fat(2, "ليزر", "LP BL BL HK", OUT_SWEEP)
            bru("HP LP BL LP HP BL HK LK BL HK LK")
            stage("[BL U U B LK")
            baby("F F D D LK")
            friend("", "LK RN RN HK", ANY)
        },
        f("Liu Kang") {
            sp("نار عالية", "F F HP", "وبالهواء")
            sp("نار واطية", "F F LP")
            sp("ركلة طائرة", "F F HK")
            sp("ركلة الدراجة", "LK~4000")
            k("HP HP BL LK LK HK LK", "28%"); k("HK LK HK LK", "22%"); k("HP LK LK HK LK", "25%")
            fat(1, "", "F F D D LK", ANY)
            fat(2, "", "[BL U D U U ]BL BL+RN", ANY)
            bru("HP LP HP BL LK HK LK HK LP LP HP")
            stage("RN BL BL LK")
            baby("D D D HK")
            friend("", "RN RN RN D+RN", ANY)
        },
        f("Kung Lao") {
            sp("رمي القبعة", "B F LP")
            sp("انتقال", "D U")
            sp("ركلة غطس", "D+HK", "بالهواء")
            sp("دوامة", "F D F RN")
            k("LK LK B+HK", "19%"); k("HP LP HP LP LK LK B+HK", "34%"); k("HP LK B+HK", "18%")
            fat(1, "القبعة", "F F B D HP", "قريب/الكنسة")
            fat(2, "", "RN BL RN BL D", ANY)
            bru("HP LP LK HK BL HP LP LK HK BL HP")
            stage("D D F F LK")
            baby("D F F HP")
            friend("", "RN LP RN LK", ANY)
        },
        f("Reptile") {
            sp("بصقة حامض", "F F HP")
            sp("كرة بطيئة", "B B LP+HP")
            sp("كرة سريعة", "F F LP+HP")
            sp("زحلقة", "B+LP+LK+BL")
            sp("اختفاء", "[BL U D HK")
            sp("كوع عكسي", "B F LK")
            k("HP HP D+LP", "18%"); k("HK HK B+HK", "21%"); k("HP HP HK B+HK", "24%")
            fat(1, "", "B F D BL", HALF)
            fat(2, "", "[BL F F U U ]BL HK", SWEEP)
            bru("HP BL HK HK BL HP LP LK LK BL LP")
            stage("BL RN BL BL")
            baby("F F B D LK")
            friend("", "D F F B HK", CLOSE)
        },
        f("Ermac") {
            sp("نار", "D B LP")
            sp("انتقال وضربة", "D B HP", "وبالهواء")
            sp("رفع وضرب", "B D B HK")
            k("HK LP", "15%"); k("HK HK LK B+HK", "23%"); k("HP HP B+LP D F LP", "19%"); k("HP HP B+LP HK B+LK", "24%")
            fat(1, "", "RN BL RN RN HK", "قريب • ما تشتغل على SNES")
            fat(2, "", "[BL D U D D D ]BL BL", SWEEP)
            bru("HP HP LP BL HK LK BL HP LP LK HK")
            stage("RN RN RN RN LK")
        },
        f("Jax") {
            sp("صاروخ", "B F HP")
            sp("صاروخين", "F F B B HP")
            sp("مسكة", "F F LP")
            sp("ضربة الأرض", "LK~3000")
            sp("لكمة اندفاع", "F F HK")
            k("HK HK B+HK", "19%"); k("HP HP BL LP B+HP", "27%"); k("HK HK D+HP HP BL LP B+HP", "33%")
            fat(1, "", "[BL U D F U ]BL", CLOSE)
            fat(2, "", "RN BL RN RN LK", FAR)
            bru("HP HP HP BL LP HP HP HP BL LP HP")
            stage("D F D LP")
            baby("D D D LK")
            friend("", "LK RN RN LK", ANY)
        },
        f("Sonya") {
            sp("حلقات", "D F LP")
            sp("مسكة رجل", "D+LP+BL")
            sp("لكمة طائرة", "F B HP")
            sp("ركلة الدراجة", "B B D HK")
            k("HP HP LP B+HP", "22%"); k("HK HK HP HP LP B+HP", "31%"); k("HK HP HP LP B+HP", "27%")
            k("HK HP HP U+LP", "23%"); k("HP HP U+LP", "18%"); k("HK HP HP U+HP", "23%")
            k("HK HK HP HP U+LP", "27%"); k("HK HK B+HK", "19%")
            fat(1, "", "B F D D RN", ANY)
            fat(2, "", "[BL [RN U U B D", FAR)
            bru("HP LK BL HP LK BL HP LP BL HK LK")
            stage("F F D HP")
            baby("D D F LK")
            friend("", "B F B D RN", ANY)
        },
        f("Kitana") {
            sp("رمي مراوح", "F F LP+HP", "وبالهواء")
            sp("رفع بالمروحة", "B B B HP")
            sp("لكمة طائرة", "D B HP")
            k("HK HK LK B+HK", "23%"); k("HP HP B+LP F+HP", "25%")
            fat(1, "قبلة", "RN RN BL BL LK", CLOSE)
            fat(2, "", "B D F F HK", CLOSE)
            bru("HP HP BL HK BL LK BL LP BL HP BL")
            stage("F D D LK")
            baby("F F D F HK")
            friend("", "D B F F LP", ANY)
        },
        f("Mileena") {
            sp("رمي ساي", "HP~2000", "وبالهواء")
            sp("انتقال وركلة", "F F LK")
            sp("دحرجة", "B B D HK")
            k("HP HP U+LP D+LP", "22%"); k("HK HK U+LK U+HK", "23%"); k("HP HP HK HK U+LK U+HK", "30%")
            fat(1, "", "B B B F LK", FULL)
            fat(2, "", "D F D F LP", CLOSE)
            bru("HP LP LP HP BL HK LK HK BL HP LP")
            stage("D D D LP")
            baby("D D F F HP")
            friend("", "D B F HP", ANY)
        },
        f("Jade") {
            sp("بومرنگ", "B F LP")
            sp("بومرنگ لفوق", "B F HP")
            sp("بومرنگ لجوة", "B F LK")
            sp("بومرنگ راجع", "B B F LP")
            sp("ركلة الظل", "D F LK")
            sp("درع", "B F HK")
            k("HP HP D+LP D+HP", "22%"); k("HK HK LK B+HK", "23%"); k("HP HP D+LP LK HK B+LK B+HK", "25%")
            fat(1, "", "[BL U U D F ]BL HP", CLOSE)
            fat(2, "", "RN RN RN BL RN", CLOSE)
            bru("HP LK HP LP HK HK LK BL BL HP HK")
            stage("B F D RN")
            baby("D D F D HK")
            friend("", "B D B B HK", ANY)
        },
        f("Cyrax") {
            sp("شبكة", "B B LK")
            sp("قنبلة قريبة", "[LK B B HK")
            sp("قنبلة بعيدة", "[LK F F HK")
            sp("انتقال", "F D BL")
            k("HP HP LP", "18%"); k("HK HK B+HK", "19%"); k("HP HP HK HP HK B+HK", "30%")
            fat(1, "", "[BL D D U D ]BL HP", ANY)
            fat(2, "تفجير", "[BL D D F U ]BL RN", CLOSE)
            bru("HP HK HP HK HK HP HK HP HK LK LP")
            stage("RN BL RN")
            baby("F F B HP")
            friend("", "RN RN RN U", ANY)
        },
        f("Sektor") {
            sp("صاروخ", "F F LP")
            sp("صاروخ ملاحق", "F D B HP")
            sp("انتقال وضربة", "F F LK", "وبالهواء")
            k("HK HK", "15%"); k("HP HP HK B+HK", "22%"); k("HP HP HK HK B+HK", "26%"); k("HP HP D+LP", "18%")
            fat(1, "", "LP RN RN BL", SWEEP)
            fat(2, "نار", "F F F B BL", HALF)
            bru("HP HP BL BL HK HK LK LK LP LP HP")
            stage("RN RN RN D")
            baby("B D D D HK")
            friend("", "RN RN RN RN D", FAR)
        },
        f("Smoke (Cyborg)") {
            sp("رمح", "B B LP")
            sp("انتقال وضربة", "F F LK", "وبالهواء")
            sp("اختفاء", "[BL U U RN")
            k("HP HP LK HK LP", "26%"); k("HK HK LP", "19%"); k("HP HP HK", "18%"); k("HP HP B+LP", "18%")
            fat(1, "", "[BL U U F D", FAR)
            fat(2, "قنبلة", "[BL [RN D D F U", SWEEP)
            bru("HP LK LK HK BL BL LP LP HP BL BL")
            stage("F F D LK")
            baby("D D B B HK")
            friend("", "RN RN RN HK", FAR)
        },
        f("Kabal") {
            sp("بلازما", "B B HP", "وبالهواء")
            sp("اندفاع", "B F LK")
            sp("منشار أرضي", "B B B RN")
            k("HP HP D+HP", "13%"); k("LK LK HP HP D+HP", "15%"); k("HP HP HK B+HK", "25%")
            k("HP HP D+LP D+HP", "17%"); k("HK LK B+HK", "18%"); k("HK LK HK B+HK", "24%")
            fat(1, "", "D D B F BL", "الكنسة/نص الشاشة")
            fat(2, "", "RN BL BL BL HK", CLOSE)
            bru("HP BL LK LK LK HK LP LP LP HP LP")
            stage("BL BL HK")
            baby("RN RN LK")
            friend("", "RN LK RN RN U", ANY)
        },
        f("Nightwolf") {
            sp("سهم", "D B LP")
            sp("فأس", "D F HP")
            sp("كتف", "F F LK")
            sp("عاكس", "B B B HK")
            k("HK HK B+HK", "19%"); k("HP HP LP D F+HP", "23%"); k("HP HP LP HK", "22%")
            k("LK HP HP LP D F+HP", "28%"); k("HK HP HP LP HK", "27%")
            fat(1, "", "[BL U U B F ]BL BL", CLOSE)
            fat(2, "برق", "B B D HP", HALF)
            bru("HP HP HK LK LK BL BL LP LP HP HK")
            stage("RN RN BL")
            baby("F B F B LP")
            friend("", "RN RN RN D", FAR)
        },
        f("Sindel") {
            sp("نار", "F F LP")
            sp("صرخة", "F F F HP")
            sp("طيران", "B B F HK")
            sp("نار بالهواء", "D F LK", "بالهواء")
            k("HP HP D+HP", "19%"); k("HP HP LP HK", "25%"); k("HK HP HP D+HP", "27%")
            k("HK HP HP LP HK", "33%"); k("HK HK B+HK", "19%")
            fat(1, "", "RN RN BL RN BL", SWEEP)
            fat(2, "صرخة", "RN BL BL BL+RN", CLOSE)
            bru("HP BL LK BL LK HK BL HK LK BL LP")
            stage("D D D LP")
            baby("RN RN RN U")
            friend("", "RN RN RN RN RN U", ANY)
        },
        f("Stryker") {
            sp("قنبلة واطية", "D B LP")
            sp("قنبلة عالية", "D B HP")
            sp("عصا تعثير", "F B LP")
            sp("رمي عصا", "F F HK")
            sp("رشاش", "B F HP")
            k("HP HP LP", "18%"); k("HK HP HP LP", "23%"); k("HK LK B+LP B+HK", "23%"); k("HK LK B+HK", "19%")
            fat(1, "تفجير", "D F D F BL", CLOSE)
            fat(2, "صاعق", "F F F LK", FULL)
            bru("HP LP HK LK HP LP LK HK HP LK LK")
            stage("[BL F U U+HK")
            baby("D F F B HP")
            friend("", "LP RN RN LP", ANY)
        },
        f("Shang Tsung") {
            sp("جمجمة", "B B HP")
            sp("جمجمتين", "B B F HP")
            sp("3 جماجم", "B B F F HP")
            sp("بركان", "F B B LK")
            fat(1, "", "[LP D F F D ]LP", CLOSE)
            fat(2, "سرقة الروح", "[LP RN BL RN BL ]LP", CLOSE)
            bru("HP BL BL BL LK HP LP LP BL BL BL")
            stage("[BL U U B LP")
            baby("RN RN RN LK")
            friend("", "LK RN RN D", ANY)
            morph("Cyrax", "BL BL BL"); morph("Ermac", "D D U"); morph("Jade", "F F D D+BL")
            morph("Jax", "F F D LP"); morph("Kabal", "LP BL HK"); morph("Kano", "B F BL", "بسرعة")
            morph("Kitana", "F D F RN"); morph("Kung Lao", "RN RN BL RN"); morph("Liu Kang", "[BL F D B U ]BL F")
            morph("Mileena", "RN BL HK"); morph("Nightwolf", "U U U"); morph("Noob Saibot", "F D D B HK", "سيگا بس")
            morph("Rain", "RN BL LK", "سيگا بس"); morph("Reptile", "RN BL BL HK"); morph("Scorpion", "D D F LP")
            morph("Sektor", "D F B RN"); morph("Sindel", "B D B LK"); morph("Smoke", "F F LP")
            morph("Sonya", "D+LP+BL+RN"); morph("Stryker", "F F F HK"); morph("Classic Sub-Zero", "BL BL RN RN")
            morph("Sub-Zero", "F D F HP")
        },
        f("Noob Saibot") {
            sp("نار تلغي البلوك", "D F LP")
            sp("انتقال ورمي", "D U")
            sp("رمي الظل", "F F HP")
            k("LK LK LK LK", "23%"); k("HP HP LP HK", "22%")
            bru("HP LK LP BL LK HK HP LP BL LK HK")
            stage("D F BL", "قريب • SNES بس")
            baby("F F F LP", "أي مكان • SNES بس")
        },
        f("Rain") {
            sp("كرة التحكم", "D F HP")
            sp("رفع بالبرق", "B B HP")
            sp("ركلة دائرية", "B+HK")
            k("HP HP LP HP", "22%"); k("HK HK LK HK B+HK", "29%"); k("HK HK LP HP", "21%")
            bru("HP HP BL LK HK BL LK HK BL HP LP")
            stage("F D F LK", "قريب • SNES بس")
            baby("F B B HP", "أي مكان • SNES بس")
        },
        f("Smoke (Human)") {
            sp("رمح", "B B LP")
            sp("انتقال وضربة", "D B HP", "وبالهواء")
            k("HK LP", "15%"); k("HK D+LP D+HP", "18%"); k("HP HP U+LP", "19%"); k("HP HP HK B+HK", "24%"); k("HK HK LK B+HK", "23%")
            fat(1, "", "RN BL RN RN HK", CLOSE)
            bru("HP HP BL LK HK HP HK HP HK LP LK")
            stage("[BL F U U ]BL LP")
            baby("D B B F HP")
        },
    )
}
