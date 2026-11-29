package app.tree.shared

/**
 * A chat wallpaper as the reference describes one (docs/WALLPAPER_PREMIUM_SPEC.md A.1):
 * the built-in default, colours (1 solid, 2 linear gradient, 3-4 freeform
 * "motion" gradient) with an optional pattern at an intensity, or a photo
 * (blurred, motion parallax). Patterns are our own drawings (the
 * reference's are its server's art), see [PATTERNS].
 *
 * As text (`spec`, also what a chat wallpaper sends for both sides):
 * `kind;c1,c2,c3,c4;rotation;pattern;intensity;motion;blurred` with kind
 * d (default) / c (colours) / p (photo), colours as RRGGBB hex,
 * intensity -100..100.
 */
data class Wallpaper(
    val kind: String = "d",
    val colors: List<Long> = DEFAULT_COLORS,
    val rotation: Int = 45,
    /** 0: none, else one of [PATTERNS] (1-based). */
    val pattern: Int = 1,
    /** Pattern alpha in percent; negative: the gradient seen only through the pattern (dark themes). */
    val intensity: Int = 34,
    /** Moves with the device (photo) / colours move when a message is sent (gradient). */
    val motion: Boolean = false,
    val blurred: Boolean = false,
) {
    val isDefault get() = kind == "d"
    val isPhoto get() = kind == "p"
    val isGradient get() = colors.size >= 2

    fun spec(): String = listOf(
        kind, colors.joinToString(",") { "%06x".format(it and 0xFFFFFF) }, rotation.toString(), pattern.toString(),
        intensity.toString(), if (motion) "1" else "0", if (blurred) "1" else "0",
    ).joinToString(";")

    companion object {
        /** The reference's default day wallpaper (Theme.java:9833) at intensity 34 (:9838). */
        val DEFAULT_COLORS = listOf(0xdbddbbL, 0x6ba587L, 0xd5d88dL, 0x88b884L)
        val DEFAULT = Wallpaper()
        /**
         * Default night: our dark theme is the reference's "Night" (night.attheme),
         * whose every accent gets these colours at intensity -57: the gradient
         * seen only through the pattern, on black (Theme.java:1806-1816).
         */
        val DEFAULT_NIGHT = Wallpaper("d", listOf(0x6c7fa6L, 0x2e344bL, 0x7874a7L, 0x333258L), 0, 1, -57)

        /** Our patterns (names), drawn by the apps. 0 = none. */
        val PATTERNS = listOf("leaves", "sprouts", "dots", "rings")

        fun parse(spec: String?): Wallpaper? {
            if (spec.isNullOrBlank()) return null
            val p = spec.split(';')
            if (p.size != 7 || p[0] !in setOf("d", "c", "p")) return null
            val colors = p[1].split(',').filter { it.isNotEmpty() }.map { it.toLongOrNull(16) ?: return null }.take(4)
            if (p[0] == "c" && colors.isEmpty()) return null
            return Wallpaper(
                p[0], if (p[0] == "d" && colors.isEmpty()) DEFAULT_COLORS else colors,
                p[2].toIntOrNull()?.let { (it % 360 + 360) % 360 } ?: 45,
                p[3].toIntOrNull()?.coerceIn(0, PATTERNS.size) ?: 0,
                p[4].toIntOrNull()?.coerceIn(-100, 100) ?: 0,
                p[5] == "1", p[6] == "1",
            )
        }

        private fun c(vararg v: Long) = v.toList()

        /**
         * The reference's preset wallpapers (Theme.java:3988-4001, the "Blue"
         * day theme accents 1-15; :4012-4024 "Dark Blue" for night): the 4
         * background colours, the rotation and the pattern intensity of each.
         * Its patterns come from its server; ours stand in for them.
         */
        val PRESETS_DAY: List<Wallpaper> = listOf(
            Triple(c(0xdfe2a0, 0xbad89d, 0xe2dea7, 0x9ec790), 180, 52), Triple(c(0xf1b290, 0xeccf94, 0xe7b384, 0xebdea8), 45, 46),
            Triple(c(0xd7c1e9, 0xe8bdd6, 0xd2aee9, 0xeccb88), 0, 57), Triple(c(0xd7b89e, 0xe6dec2, 0xdac5ae, 0xe5dcbf), 45, 45),
            Triple(c(0xec9e73, 0xe8d085, 0xeea677, 0xede4a9), 180, 64), Triple(c(0xcbb0e4, 0xebc8e9, 0xdfa8d1, 0xedc8a8), 0, 52),
            Triple(c(0x9bbce7, 0xc0d9f3, 0x95c3eb, 0xbbd5e8), 0, 35), Triple(c(0x91c5ec, 0xbfdfec, 0xb5e1d9, 0xbfdbe8), 0, 36),
            Triple(c(0x9bc982, 0xe0dd93, 0xbed595, 0xd1db97), 0, 41), Triple(c(0xe4a1c1, 0xe9bed6, 0xcca8e1, 0xefcbd7), 0, 50),
            Triple(c(0xe3ae7d, 0xecd5a2, 0xdfb076, 0xecd694), 0, 50), Triple(c(0xb8aaea, 0xc5c9ee, 0xb3b1e2, 0xdfbeed), 0, 35),
            Triple(c(0xeb9c79, 0xf0bd99, 0xe79db4, 0xf3b182), 0, 38), Triple(c(0xd3bc74, 0xe9df9e, 0xe0c88b, 0xe5d397), 0, 37),
            Triple(c(0xa0aace, 0xcacedd, 0xa6add2, 0xcacee8), 0, 30),
        ).mapIndexed { i, (cs, rot, inten) -> Wallpaper("c", cs, rot, i % PATTERNS.size + 1, inten) }

        val PRESETS_NIGHT: List<Wallpaper> = listOf(
            Triple(c(0x271e2e, 0x110e13, 0x2b1e2b, 0x161227), 225, 40), Triple(c(0x171a22, 0x26262e, 0x15151b, 0x1a1916), 45, 40),
            Triple(c(0x071e1f, 0x141d26, 0x0c151a, 0x0d272c), 225, 31), Triple(c(0x100f13, 0x221a27, 0x0e0f13, 0x271d29), 135, 50),
            Triple(c(0x0e1811, 0x1f2818, 0x0b170f, 0x171d19), 45, 25), Triple(c(0x0b131c, 0x192330, 0x131822, 0x172331), 225, 34),
            Triple(c(0x1d2129, 0x12161a, 0x17242d, 0x111521), 45, 35), Triple(c(0x202c2a, 0x141a1e, 0x16202b, 0x051717), 0, 35),
            Triple(c(0x0e141a, 0x172431, 0x0f171e, 0x141c2b), 0, 38), Triple(c(0x162325, 0x0e1718, 0x1e2e2e, 0x121f1f), 0, 29),
            Triple(c(0x161d15, 0x172719, 0x141e14, 0x1c261a), 0, 24), Triple(c(0x24191e, 0x23171c, 0x2b1929, 0x1f141d), 0, 34),
            Triple(c(0x251b13, 0x201408, 0x2e1f15, 0x1b130a), 0, 34), Triple(c(0x1f1d29, 0x14131c, 0x292331, 0x17131b), 0, 31),
            Triple(c(0x22160e, 0x2d1d16, 0x23140c, 0x2d1924), 0, 29), Triple(c(0x272115, 0x1a160d, 0x292414, 0x1e170e), 0, 37),
            Triple(c(0x171a1b, 0x212328, 0x181a1d, 0x212228), 0, 21),
        ).mapIndexed { i, (cs, rot, inten) -> Wallpaper("c", cs, rot, i % PATTERNS.size + 1, inten) }

        /** "Set a color" presets (WallpapersListActivity.java:153-228): 9 four-colour gradients, 26 colours, black. */
        val COLORS_DAY: List<Wallpaper> = colorList(
            listOf(c(0xdbddbb, 0x6ba587, 0xd5d88d, 0x88b884), c(0x8dc0eb, 0xb9d1ea, 0xc6b1ef, 0xebd7ef), c(0x97beeb, 0xb1e9ea, 0xc6b1ef, 0xefb7dc),
                c(0x8adbf2, 0x888dec, 0xe39fea, 0x679ced), c(0xb0cdeb, 0x9fb0ea, 0xbbead5, 0xb2e3dd), c(0xdaeac8, 0xa2b4ff, 0xeccbff, 0xb9e2ff),
                c(0xdceb92, 0x8fe1d6, 0x67a3f2, 0x85d685), c(0xeaa36e, 0xf0e486, 0xf29ebf, 0xe8c06e), c(0xffc3b2, 0xe2c0ff, 0xffe7b2, 0xf8cece)),
            c(0xD3DFEA, 0xA5C5DB, 0x6F99C8, 0xD2E3A9, 0xA4D48E, 0x7DBB6E, 0xE6DDAE, 0xD5BE91, 0xCBA479, 0xEBC0B9, 0xE0A79D, 0xC97870, 0xEBB9C8,
                0xE09DB7, 0xD27593, 0xDAC2ED, 0xD3A5E7, 0xB587D2, 0xC2C2ED, 0xA5A5E7, 0x7F7FD0, 0xC2E2ED, 0xA5D6E7, 0x7FBAD0, 0xD6C2B9, 0x9C8882, 0x000000),
        )
        val COLORS_NIGHT: List<Wallpaper> = colorList(
            listOf(c(0x1e3557, 0x151a36, 0x1c4352, 0x2a4541), c(0x1d223f, 0x1d1832, 0x1b2943, 0x141631), c(0x203439, 0x102028, 0x1d3c3a, 0x172635),
                c(0x1c2731, 0x1a1c25, 0x27303b, 0x1b1b21), c(0x3a1c3a, 0x24193c, 0x392e3e, 0x1a1632), c(0x2c211b, 0x44332a, 0x22191f, 0x3b2d36),
                c(0x1e3557, 0x182036, 0x1c4352, 0x16263a), c(0x111236, 0x14424f, 0x0b2334, 0x3b315d), c(0x2d4836, 0x172b19, 0x364331, 0x103231)),
            c(0x1D2D3C, 0x111B26, 0x0B141E, 0x1F361F, 0x131F15, 0x0E1710, 0x2F2E27, 0x2A261F, 0x191817, 0x432E30, 0x2E1C1E, 0x1F1314, 0x432E3C,
                0x2E1C28, 0x1F131B, 0x3C2E43, 0x291C2E, 0x1D1221, 0x312E43, 0x1E1C2E, 0x141221, 0x2F3F3F, 0x212D30, 0x141E20, 0x272524, 0x191716, 0x000000),
        )

        private fun colorList(gradients: List<List<Long>>, solids: List<Long>) =
            gradients.map { Wallpaper("c", it, 45, 0, 0) } + solids.map { Wallpaper("c", listOf(it), 45, 0, 0) }

        /** The "Search by color" chips (WallpapersListActivity.java:231-274). */
        val SEARCH_COLORS = listOf(0x0076ffL, 0xff0000L, 0xff8a00L, 0xffca00L, 0x00e432L, 0x1fa9abL, 0x7300aaL, 0xf9bec5L, 0x734021L, 0x000000L, 0x5c585fL, 0xffffffL)
    }
}
