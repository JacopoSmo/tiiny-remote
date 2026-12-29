package app.tiinyremote

/**
 * The Science questions (5.8.142): his question bank 2.0 of 28 Dec 2026, 35 numerical items with one right number
 * each. Thirty in five fields and five "breadth" items (O1 to O5). Every reference value was recomputed by script
 * before it went in here and is kept unrounded. Asked through the Quality test's own machinery as a set of tasks the
 * app checks ([QualityMath.SCIENCE_SET]): no grader, on the phone or on the NAS, by day or 🌙 at night.
 *
 * Tolerances as in the bank, but 2% where the arithmetic is done in the model's head and dominates (C4, O2, P6, M3,
 * O4: his choice A of 28 Dec 2026). The models have no calculator in this test.
 */
object ScienceBank {
    /** The bank's version: kept in the set's id, so results of another bank never mix with these. */
    const val VERSION = "2.0"

    /**
     * One question. [ref]: the right number, in the unit the question names. Right when within [rel] of it (a share of
     * the value) or within [abs]; [exact]: a whole number that must be met. [traps]: wrong numbers a known mistake
     * gives, with the mistake in words (said with a wrong answer that matches one).
     */
    class Item(
        val id: String, val field: String, val title: String, val ref: Double,
        val rel: Double = 0.0, val abs: Double = 0.0, val exact: Boolean = false,
        val traps: List<Pair<Double, String>> = emptyList(), val question: String,
    ) {
        val taskId get() = "sci_" + id.lowercase()
    }

    /** Before every question: what to do, and the one line the app reads. */
    const val INSTRUCTION = "Solve the problem. Use the unit stated in the question. End your reply with exactly one line: " +
        "ANSWER: <number>. Do not write the unit on that line and give only one number."

    /** With every question, so the test measures reasoning and not the memory of constants (CODATA values, rounded). */
    const val CONSTANTS = "Constants, where needed: c = 299792458 m/s; h = 6.62607015e-34 J s; e = 1.602176634e-19 C; " +
        "k_B = 1.380649e-23 J/K; N_A = 6.02214076e23 /mol; R = 8.314462618 J/(mol K); F = 96485.33212 C/mol; " +
        "m_e = 9.109384e-31 kg; m_e c^2 = 510.999 keV; mu_B = 9.27401e-24 J/T; sigma = 5.670374e-8 W/(m^2 K^4); " +
        "1 rad = 206264.806 arcsec."

    fun prompt(i: Item) = INSTRUCTION + "\n\n" + CONSTANTS + "\n\n" + i.question

    val ITEMS: List<Item> = listOf(
        Item("P1", "Physics", "Muon decay length", 6561.715377728969, rel = 0.01,
            question = "A muon has a mean proper lifetime of 2.197 µs and moves at 0.995 c relative to the laboratory. What mean distance does it travel in the laboratory frame before decaying, in metres?"),
        Item("P2", "Physics", "Particle in a box", 1099.0625648500957, rel = 0.01,
            question = "An electron is confined in a one-dimensional box of width 1.00 nm with infinitely high walls. What is the wavelength of the photon absorbed in the transition n = 1 → n = 2, in nanometres?"),
        Item("P3", "Physics", "Decay inference and integrated activity", 37394655.45984193, rel = 0.005, traps = listOf(51840000.0 to "the first activity times the time, without the decay in between"),
            question = "A single radionuclide gives gross detector count rates of 520 counts/s at t = 0 and 280 counts/s at t = 6.00 h. The constant background is 40 counts/s. Each disintegration emits a photon in the measured line with probability 0.800, and each such photon is recorded with probability 0.250. Assume exponential decay, negligible dead time and no other contributions. How many disintegrations occur in the sample between the two measurements?"),
        Item("P4", "Physics", "Telescope with two constraints", 1.5957691216057308, rel = 0.005, traps = listOf(1.38403684826 to "the diffraction limit alone; the photon count asks for more"),
            question = "An ideal unobstructed circular telescope must (a) resolve a binary star separated by 0.100 arcsec at 550 nm using the Rayleigh criterion (factor 1.22), and (b) reach a photon-shot-noise signal-to-noise ratio of at least 20 for one component in a 100 s exposure. That component delivers 10.0 photons m⁻² s⁻¹ at the entrance aperture and the detection efficiency is 0.200. Neglect all other noise. What is the minimum mirror diameter that satisfies both requirements, in metres?"),
        Item("P5", "Physics", "Compton scattering", 83.633361102064, rel = 0.005,
            question = "A 100 keV photon is Compton-scattered by a free electron initially at rest. The photon is scattered through 90° relative to its original direction. What is the energy of the scattered photon, in keV? (mₑc² = 510.999 keV)"),
        Item("P6", "Physics", "Spin polarisation", 58.61060943813256, rel = 0.02, traps = listOf(67.17138099545937 to "the high-temperature (linear) approximation instead of tanh"),
            question = "Non-interacting, localised electron spins are in thermal equilibrium at 1.00 K in a magnetic field of 1.00 T. Each spin has exactly two energy levels, −µ_B·B and +µ_B·B, of equal degeneracy (µ_B = 9.27401×10⁻²⁴ J/T, k_B = 1.380649×10⁻²³ J/K). What is 100 × (N_lower − N_upper)/(N_lower + N_upper)?"),
        Item("C1", "Chemistry", "Complexation and cell potential", 0.8929422632536916, rel = 0.003, traps = listOf(1.0704203251571394 to "total copper used, not the free Cu²⁺"),
            question = "At 298.15 K a cell Zn | Zn²⁺ || Cu²⁺ | Cu has a standard potential of 1.100 V. The free Zn²⁺ concentration is 0.0100 M. Total dissolved copper is 0.00100 M; copper is present only as free Cu²⁺ and the complex CuL₂, with cumulative formation constant β₂ = 1.00×10⁸ M⁻², and the free ligand concentration is fixed at 0.100 M. Zinc forms no complexes. Treat activities as concentration / 1 M and ignore junction potentials. What is the cell potential, in volts?"),
        Item("C2", "Chemistry", "Arrhenius activation energy", 52.89646219760233, rel = 0.01,
            question = "The rate constant of a reaction doubles when the temperature rises from 298 K to 308 K. Assuming Arrhenius behaviour with a temperature-independent activation energy and pre-exponential factor, what is the activation energy, in kJ/mol?"),
        Item("C3", "Chemistry", "Two-component spectrophotometry", 195.45454545454544, rel = 0.005,
            question = "A solution contains only the absorbing species A and B. In a 1.000 cm cell its absorbances are 0.650 at wavelength λ₁ and 0.700 at λ₂. Molar absorptivities (L mol⁻¹ cm⁻¹): A: 10 000 at λ₁, 2 000 at λ₂; B: 5 000 at λ₁, 12 000 at λ₂. Beer–Lambert additivity holds. The measured solution was prepared by diluting 2.00 mL of the original sample to 10.00 mL. What was the concentration of A in the original sample, in µmol/L?"),
        Item("C4", "Chemistry", "van ’t Hoff, reversal and scaling", 25389224.17605734, rel = 0.02, traps = listOf(0.00019846105005683006 to "K of A ⇌ B at 350 K, not reversed and doubled", 5038.772090108595 to "reversed but not doubled"),
            question = "For A ⇌ B the dimensionless equilibrium constant is 1.00×10⁻⁵ at 298.15 K and the standard reaction enthalpy is +50.0 kJ/mol, independent of temperature. Using the integrated van ’t Hoff equation, what is the dimensionless equilibrium constant of 2 B ⇌ 2 A at 350.00 K?"),
        Item("C5", "Chemistry", "N₂O₄ dissociation", 0.188891094837145, rel = 0.005,
            question = "For N₂O₄(g) ⇌ 2 NO₂(g) at 298 K, the dimensionless equilibrium constant is K = 0.148, defined with partial pressures divided by p° = 1 bar. Starting from pure N₂O₄ and treating the gases as ideal, what fraction of the N₂O₄ is dissociated at equilibrium at a total pressure of 1.00 bar?"),
        Item("C6", "Chemistry", "Common-ion solubility", 17.99996759976885, rel = 0.01,
            question = "The solubility product of AgCl at 25 °C is 1.80×10⁻¹⁰. AgCl is equilibrated with 0.0100 M NaCl. Neglect activity coefficients and all silver–chloride complexes (AgCl(aq), AgCl₂⁻ etc.). What is the molar solubility of AgCl, in nmol/L?"),
        Item("B1", "Life sciences", "Carrier screening", 48.96652262196074, rel = 0.005,
            question = "An autosomal recessive disease has a prevalence of 1 in 10 000 in a population in Hardy–Weinberg equilibrium. A carrier-screening assay has a sensitivity of 95.0% for heterozygotes and a specificity of 98.0% among all individuals who are not heterozygous (including affected homozygotes). What percentage of screen-positive individuals are heterozygous carriers?"),
        Item("B2", "Life sciences", "Competitive inhibition", 50.0, rel = 0.005,
            question = "An enzyme follows Michaelis–Menten kinetics under initial-rate conditions. The substrate concentration is 3 Km and a purely competitive inhibitor is present at a free concentration of 2 Ki. What is the reaction rate as a percentage of Vmax?"),
        Item("B3", "Life sciences", "PCR with changing efficiency", 0.1750264781691093, rel = 0.005,
            question = "A deterministic PCR model starts with 10 template copies. Each of the first 15 cycles multiplies the copy number by 1.90; each of the next 15 cycles multiplies it by 1.60. Assume no other losses and no saturation. What is the final copy number, in billions (10⁹)?"),
        Item("B4", "Life sciences", "Pooled plate counts", 111.66666666666667, rel = 0.005,
            question = "Two independent plates give 110 colonies from 0.100 mL of a 10⁻⁵ dilution and 24 colonies from 0.200 mL of a 10⁻⁶ dilution. Colony counts are Poisson with mean equal to the original concentration times the original-equivalent volume plated. Dilutions are exact. What is the maximum-likelihood estimate of the original concentration, in millions of CFU/mL?"),
        Item("B5", "Life sciences", "Hill occupancy", 94.11764705882354, rel = 0.005,
            question = "Fractional receptor occupancy is assumed to follow the Hill equation θ = [L]ⁿ/(K₀.₅ⁿ + [L]ⁿ) with n = 2 and K₀.₅ = 10 nM. What percentage of receptors is occupied at 40 nM free ligand?"),
        Item("B6", "Life sciences", "Test cross with explicit mapping function", 4.531731173050455, rel = 0.005, traps = listOf(5.0 to "10 cM taken as 10% recombination, without Haldane's function"),
            question = "Two autosomal loci are 10.0 cM apart. Assume Haldane’s mapping function (no crossover interference). An AB/ab individual (coupling phase) is test-crossed to ab/ab. Assume complete dominance at both loci, equal viability and equal frequencies of the two reciprocal recombinant classes. What percentage of the offspring show the phenotype A b (dominant at A, recessive at B)?"),
        Item("M1", "Medicine and pharmacy", "Dependent sequential tests", 59.50413223140496, rel = 0.005, traps = listOf(86.86327077747988 to "the two tests taken as independent"),
            question = "Disease prevalence is 2.00%. Test 1 has sensitivity 90.0% and specificity 95.0%. Among people who are positive on test 1 and have the disease, test 2 is positive with probability 0.800; among people who are positive on test 1 and do not have the disease, test 2 is positive with probability 0.200. Do not assume independence beyond what is stated. What is the probability of disease after both tests are positive, in percent?"),
        Item("M2", "Medicine and pharmacy", "NNT from hazards", 16.0, exact = true,
            question = "In a hypothetical trial model, control-group event times are exponential with hazard 0.120 per year. Treatment multiplies the hazard by 0.750 at all times. There are no competing events and no losses to follow-up. What is the number needed to treat to prevent one event by 3.00 years, rounded up to a whole person?"),
        Item("M3", "Medicine and pharmacy", "Renal impairment and accumulation", 5.771148708711219, rel = 0.02,
            question = "A hypothetical drug follows a linear one-compartment model. Baseline total clearance is 6.00 L/h, of which 80.0% is renal. Creatinine clearance falls from 100 to 40.0 mL/min; renal drug clearance falls proportionally, non-renal clearance is unchanged and the volume of distribution stays 40.0 L. The drug is given as 200 mg instantaneous IV boluses every 8.00 h. What is the new steady-state trough concentration, in mg/L?"),
        Item("M4", "Medicine and pharmacy", "Equivalent lethality over a temperature profile", 7.083036880224506, rel = 0.005,
            question = "In an ideal log-linear thermal-inactivation model, D₁₂₁ = 1.50 min and z = 10.0 °C. A product is held at exactly 111 °C for 3.00 min, then 121 °C for 4.00 min, then 126 °C for 2.00 min; transitions are instantaneous and the model applies throughout. What is the total log₁₀ reduction?"),
        Item("M5", "Medicine and pharmacy", "Accumulation ratio", 1.6579630871775028, rel = 0.005,
            question = "A drug with linear one-compartment kinetics and a constant elimination half-life of 6.00 h is given as equal instantaneous IV boluses every 8.00 h. What is the ratio of the steady-state peak concentration to the peak after the first dose?"),
        Item("M6", "Medicine and pharmacy", "Two conditionally independent tests", 86.86327077747988, rel = 0.005,
            question = "A test has a sensitivity of 90% and a specificity of 95%; prevalence is 2%. A patient tests positive twice, the two results being independent given the disease state. What is the probability of disease, in percent?"),
        Item("S1", "Statistics and methods", "Paired confidence interval", 3.7152000000000003, rel = 0.005,
            question = "Twenty-five independent participants are measured before and after an intervention. The sample standard deviations are 15.0 (before) and 12.0 (after), and the within-participant sample correlation is 0.800. Assume normally distributed differences and use t = 2.064 (24 df). What is the half-width of the two-sided 95% confidence interval for the mean paired difference?"),
        Item("S2", "Statistics and methods", "Dependent multiple testing", 51.52240746762966, rel = 0.005, traps = listOf(64.15140775914581 to "independent tests at 0.05 each, without the latent state"),
            question = "On each experimental run a latent state is drawn: L with probability 0.5 or H with probability 0.5. Twenty true null hypotheses are tested. Given the state, rejections are independent, with rejection probability 0.0100 in state L and 0.0900 in state H. What is the unconditional probability of at least one false positive, in percent?"),
        Item("S3", "Statistics and methods", "Sample size", 63.0, exact = true,
            question = "Two independent groups of equal size are compared by a two-sided z-test of means at α = 0.05 with 80% power, using the normal approximation n = 2(z₀.₉₇₅ + z₀.₈₀)²σ²/δ². The common standard deviation is 10 and the difference to detect is 5; ignore attrition. How many subjects are needed per group, rounded up to a whole number?"),
        Item("S4", "Statistics and methods", "Correlated uncertainties", 2.4083189157584592, rel = 0.005, traps = listOf(3.605551275463989 to "the correlation left out"),
            question = "A density is calculated as mass / volume. The relative standard uncertainties are 2.00% (mass) and 3.00% (volume), and the correlation coefficient between their errors is +0.600. Using first-order (GUM) propagation, what is the relative standard uncertainty of the density, in percent?"),
        Item("S5", "Statistics and methods", "McNemar for matched pairs", 13.333333333333334, rel = 0.005, traps = listOf(8.080808080808081 to "the unmatched chi-square of the 2 × 2 table"),
            question = "In a matched case–control study with 100 independent case–control pairs: 30 pairs have both members exposed, 40 neither, 25 only the case exposed and 5 only the control exposed. What is the asymptotic McNemar chi-square statistic without continuity correction?"),
        Item("S6", "Statistics and methods", "Mixture-prior Bayesian update", 0.79, rel = 0.005,
            question = "A success probability p has prior 0.5·Beta(1, 9) + 0.5·Beta(9, 1). Ten independent Bernoulli trials given p yield 7 successes and 3 failures. What is the posterior mean of p?"),
        Item("O1", "Breadth", "Impurity with a response factor", 0.20204081632653062, rel = 0.005, traps = listOf(0.1616326530612245 to "the response factor left out", 0.198 to "not on the anhydrous basis"),
            question = "An impurity in a drug substance is quantified by HPLC against an external standard of the drug substance itself. The standard solution is prepared at a nominal 0.00100 mg/mL from a reference standard of assay 99.0% (as is) and gives a peak area of 1500. The sample solution contains 1.00 mg/mL of the drug substance as weighed (as is); the sample has a water content of 2.00% w/w. The impurity peak area in the sample is 2400. The relative response factor of the impurity is 0.800, defined as (detector response per unit concentration of impurity) / (response per unit concentration of drug substance). Responses are linear through the origin. What is the impurity content, in % w/w on the anhydrous basis?"),
        Item("O2", "Breadth", "Transient diffusion", 30.800959122349568, rel = 0.02,
            question = "A solute diffuses into a thick slab that can be treated as semi-infinite. At t = 0 the slab contains no solute; from then on its surface concentration is held constant at C_s. The diffusion coefficient is 1.00×10⁻¹⁰ m²/s and constant. After how many minutes does the concentration at a depth of 1.00 mm first reach 10.0% of C_s?"),
        Item("O3", "Breadth", "Confounding and standardisation", -7.0, abs = 0.05, traps = listOf(8.75 to "the crude difference, confounded by severity"),
            question = "In an observational study, disease severity is the only confounder and stratification by it is sufficient for exchangeability. Mild patients: 100 treated (5 events), 500 untreated (50 events). Severe patients: 300 treated (90 events), 100 untreated (40 events). Standardise to the severity distribution of the whole study population. What is the standardised risk difference (treated minus untreated), in percentage points? Give a negative number if treatment reduces risk."),
        Item("O4", "Breadth", "Radiative balance", 288.06378221754153, rel = 0.02, traps = listOf(254.57814481944655 to "the temperature without an atmosphere"),
            question = "The solar constant is 1361 W/m², the planetary (Bond) albedo 0.300, and σ = 5.670374×10⁻⁸ W m⁻² K⁻⁴. Model the atmosphere as a single isothermal layer that is fully transparent to sunlight and has a long-wave absorptivity = emissivity of 0.780; the surface is a black body in the long-wave. Assume global radiative equilibrium with no other energy fluxes. What is the surface temperature, in kelvin?"),
        Item("O5", "Breadth", "Stereoisomer count", 4.0, exact = true,
            question = "How many stereoisomers (counting each enantiomer separately and each meso form once) exist for 2,3,4-trihydroxypentanedioic acid, HOOC–CH(OH)–CH(OH)–CH(OH)–COOH?"),
    )

    fun item(id: String): Item? = ITEMS.firstOrNull { it.id == id }

    /** The questions as tasks of the Quality test, each checked by the app ("sci=P1"). Room for a full worked answer. */
    fun tasks(): List<QualityTask> = ITEMS.map {
        QualityTask(it.taskId, "${it.id} · ${it.title}", prompt(it), "The right number is ${ScienceCheck.shown(it.ref)}.", maxTokens = 4000, check = "sci=${it.id}")
    }
}

/** Reads the one line "ANSWER: <number>" and says whether the number is right. Pure, so it is tested. */
object ScienceCheck {
    enum class Outcome { RIGHT, WRONG, FORMAT, NONE }

    class Result(val outcome: Outcome, val given: Double?, val why: String)

    private val SUPER = mapOf('⁰' to '0', '¹' to '1', '²' to '2', '³' to '3', '⁴' to '4', '⁵' to '5', '⁶' to '6', '⁷' to '7', '⁸' to '8', '⁹' to '9', '⁻' to '-', '⁺' to '+')
    private val NUMBER = Regex("[-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][-+]?\\d+)?")

    /** A number as the log and the reasons show it: six significant digits, no exponent for everyday sizes. */
    fun shown(v: Double): String {
        if (v == Math.rint(v) && Math.abs(v) < 1e7) return v.toLong().toString()
        val a = Math.abs(v)
        return if (a >= 1e7 || a < 1e-3) String.format(java.util.Locale.US, "%.5e", v) else java.math.BigDecimal(v).round(java.math.MathContext(6)).stripTrailingZeros().toPlainString()
    }

    /**
     * The numbers on an answer line, in every way a model writes one: signs (also the typographic minus), decimals,
     * 1.23e7, 1.23×10^7, 1.23 × 10⁷, thousands with commas or spaces, and a decimal comma where no thousands
     * separator stands. Units and words are left out.
     */
    internal fun numbers(line: String, commaIsDecimal: Boolean = false): List<Double> {
        var t = (if (commaIsDecimal) line.replace(',', '.') else line).replace('−', '-').replace('–', '-').replace("**", "").replace("`", "").replace("$", "")
        // 10⁷ and 10^{7} to 10^7.
        t = Regex("10\\s*([⁰¹²³⁴⁵⁶⁷⁸⁹⁻⁺]+)").replace(t) { m -> "10^" + m.groupValues[1].map { SUPER[it] ?: it }.joinToString("") }
        t = Regex("10\\s*\\^\\s*\\{?\\s*\\(?([-+]?\\d+)\\)?\\s*\\}?").replace(t) { m -> "10^" + m.groupValues[1] }
        // Thousands: 37,394,700 and 37 394 700 (also with thin or no-break spaces).
        t = Regex("(?<![\\d.,])\\d{1,3}(?:,\\d{3})+(?![\\d,])").replace(t) { it.value.replace(",", "") }
        t = Regex("(?<![\\d.,])\\d{1,3}(?:[ \u00A0\u202F\u2009]\\d{3})+(?!\\d)").replace(t) { it.value.filter { c -> c.isDigit() } }
        // A decimal comma: one comma between digits that is no thousands separator (those are gone).
        t = Regex("(?<=\\d),(?=\\d)").replace(t, ".")
        // a × 10^b, a * 10^b, a x 10^b, a \times 10^b, a · 10^b to a e b; a bare 10^b to 1eb.
        t = Regex("([-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+))\\s*(?:×|x|X|\\*|·|\\\\times|\\\\cdot)\\s*10\\^([-+]?\\d+)").replace(t) { m -> m.groupValues[1] + "e" + m.groupValues[2] }
        t = Regex("(?<![\\d.eE])10\\^([-+]?\\d+)").replace(t) { m -> "1e" + m.groupValues[1] }
        return NUMBER.findAll(t).mapNotNull { it.value.toDoubleOrNull() }.toList()
    }

    /** What follows "ANSWER:" on the last line that holds it (in bold or not, also after other words), or null. */
    internal fun answerLine(text: String): String? {
        val mark = Regex("(?i)\\banswer\\b[\\s*_`]*[:=]")
        val lines = text.lines()
        val at = lines.indexOfLast { mark.containsMatchIn(it) }.takeIf { it >= 0 } ?: return null
        val rest = lines[at].substring(mark.findAll(lines[at]).last().range.last + 1)
        // "ANSWER:" with the number on the next line: that line counts.
        return if (rest.none { it.isDigit() }) lines.drop(at + 1).firstOrNull { it.isNotBlank() } ?: rest else rest
    }

    /** In place of an answer's text that is gone, where the answer had reached the length limit without a result. */
    const val OUT_OF_ROOM = "(no answer within the room)"
    const val NOT_SOLVED = "not solved: the answer reached the length limit without a result"

    /**
     * An answer that is one number and nothing else (5.8.150): it counts without "ANSWER:" in front. On 28 Dec 2026 a
     * model's whole answer was "63", the right number. One line, short, no words: "63 subjects" is no such answer.
     */
    internal fun bare(text: String): String? = text.trim().takeIf { t ->
        '\n' !in t && t.length <= 40 && t.none { c -> c.isLetter() && c !in "eExX" } && numbers(t).size == 1
    }

    /**
     * [cut]: the answer stopped at the length limit (after the thinking had used up its room, where the model thinks).
     * Without a readable result that is "not solved" and counts as wrong (5.8.150, his choice A of 29 Dec 2026): two
     * models thought a question through 16k and 32k tokens and wrote 12,000 characters more without a count. A
     * formatting slip in an answer that ended by itself stays uncounted.
     */
    fun judge(item: ScienceBank.Item, answer: String, cut: Boolean = false): Result {
        val r = judgeText(item, answer)
        return if (cut && (r.outcome == Outcome.FORMAT || r.outcome == Outcome.NONE)) Result(Outcome.WRONG, null, "$NOT_SOLVED (counted as wrong; checked by the app)") else r
    }

    private fun judgeText(item: ScienceBank.Item, answer: String): Result {
        val text = answer.withoutThinking().trim()
        if (text.isBlank()) return Result(Outcome.NONE, null, "no answer")
        val line = answerLine(text) ?: bare(text) ?: return Result(Outcome.FORMAT, null, "no line \"ANSWER: <number>\"")
        val all = numbers(line)
        if (all.size != 1) return Result(Outcome.FORMAT, null, if (all.isEmpty()) "no number on the ANSWER line" else "${all.size} numbers on the ANSWER line")
        fun right(v: Double) = if (item.exact) v == item.ref else Math.abs(v - item.ref) <= maxOf(item.abs, item.rel * Math.abs(item.ref))
        // "83,633" may be a decimal comma or a thousands separator: read as written first, and where that is wrong
        // and the other reading is right, the other reading counts.
        val x = all[0].takeIf { right(it) } ?: numbers(line, commaIsDecimal = true).singleOrNull()?.takeIf { right(it) } ?: all[0]
        if (right(x)) return Result(Outcome.RIGHT, x, "${shown(x)}, right (${shown(item.ref)}; checked by the app)")
        // A known mistake's number: within half a per cent of it.
        val trap = item.traps.firstOrNull { (v, _) -> Math.abs(x - v) <= 0.005 * Math.abs(v) }
        return Result(Outcome.WRONG, x, "wrong: ${shown(x)}, not ${shown(item.ref)}" + (trap?.let { ". That is " + it.second } ?: "") + " (checked by the app)")
    }

    private fun one(s: String, most: Int) = s.replace(Regex("\\s+"), " ").trim().let { if (it.length > most) it.take(most).trimEnd() + "…" else it }

    /**
     * What a model wrote where its answer was wrong or couldn't be read (5.8.148), one entry per such question: the
     * number expected, what the app read, and the ANSWER line itself, or the end of the answer where there is none.
     * The pilot of 28 Dec 2026 left only counts in the log: nothing said how Sage went wrong in four questions, nor
     * why two models' O5 had no readable line. [flags]: per item id, how the answer came about ("twice the room" …).
     */
    fun details(answers: Map<String, String>, flags: Map<String, String> = emptyMap(), cut: Set<String> = emptySet()): List<String> = ScienceBank.ITEMS.mapNotNull { i ->
        val a = answers[i.id] ?: return@mapNotNull null
        val r = judge(i, a, i.id in cut)
        if (r.outcome == Outcome.RIGHT) return@mapNotNull null
        val text = a.withoutThinking().trim()
        val line = answerLine(text)
        "${i.id} (${i.title}), expected ${shown(i.ref)}: " + when (r.outcome) {
            Outcome.WRONG -> (if (r.given == null) "$NOT_SOLVED, counted as wrong" else "wrong, read as ${shown(r.given)}") + (if (". That is " in r.why) " (" + r.why.substringAfter(". That is ").substringBefore(" (checked") + ")" else "")
            Outcome.NONE -> "no answer"
            else -> r.why
        } + (when {
            text.isEmpty() -> ""
            text == OUT_OF_ROOM -> ""
            line != null -> "; its ANSWER line: «" + one(line, 120) + "»"
            else -> "; ${fmtTokens(text.length)} characters, ending: «" + one(text.takeLast(600), 600).takeLast(160) + "»"
        }) + (flags[i.id]?.takeIf { it.isNotEmpty() }?.let { " [$it]" } ?: "")
    }

    /**
     * One model's answers to the set in words, for the log: right and wrong of those that count, format failures and
     * missing answers apart, and the known mistakes it made. [answers]: item id to answer text ("" for none).
     */
    fun summary(answers: Map<String, String>, cut: Set<String> = emptySet()): String {
        val res = ScienceBank.ITEMS.mapNotNull { i -> answers[i.id]?.let { i to judge(i, it, i.id in cut) } }
        fun n(o: Outcome) = res.count { it.second.outcome == o }
        val traps = res.filter { it.second.outcome == Outcome.WRONG && ". That is " in it.second.why }.map { it.first.id }
        val wrong = res.filter { it.second.outcome == Outcome.WRONG }.map { it.first.id }
        return "${n(Outcome.RIGHT)} right and ${n(Outcome.WRONG)} wrong of ${n(Outcome.RIGHT) + n(Outcome.WRONG)} that count" +
            (if (wrong.isNotEmpty()) " (wrong: ${wrong.joinToString(", ")})" else "") +
            (res.filter { it.second.outcome == Outcome.WRONG && it.second.given == null }.map { it.first.id }.takeIf { it.isNotEmpty() }?.let { "; of those not solved within the room: ${it.joinToString(", ")}" } ?: "") +
            (if (n(Outcome.FORMAT) > 0) "; ${n(Outcome.FORMAT)} without a readable ANSWER line (${res.filter { it.second.outcome == Outcome.FORMAT }.joinToString(", ") { it.first.id }})" else "") +
            (if (n(Outcome.NONE) > 0) "; ${n(Outcome.NONE)} without an answer (${res.filter { it.second.outcome == Outcome.NONE }.joinToString(", ") { it.first.id }})" else "") +
            (if (traps.isNotEmpty()) "; a known mistake in ${traps.joinToString(", ")}" else "")
    }
}
