package com.furigana.overlay

data class ExampleSentenceInfo(
    val japanese: String,
    val english: String = "",
    val isInGameMined: Boolean = false
)

/**
 * Provides helpful contextual Japanese example sentences for Library & Quiz cards:
 * 1. Always prefers real in-game mined sentences (when longer than the word itself).
 * 2. Falls back to curated everyday/game example sentences for high-frequency kanji & vocab.
 * 3. Finally falls back to fast offline JMdict prefix compound usage from `furilens_dict.db`.
 */
object ExampleSentenceProvider {

    private val CURATED: Map<String, Pair<String, String>> = mapOf(
        "音" to ("音を大きくしてみてください" to "Try turning the volume up"),
        "音声" to ("音声をオンにしてください" to "Please turn audio on"),
        "音楽" to ("音楽に合わせて踊ろう" to "Let's dance to the music"),
        "時間" to ("もう少し時間がほしい" to "I want a little more time"),
        "緊張" to ("かなり緊張してきました！" to "I'm getting really nervous!"),
        "実力" to ("実力を発揮するチャンスだ" to "It's a chance to show your real ability"),
        "不足" to ("まだまだ実力不足です" to "I'm still lacking experience"),
        "試験" to ("中間試験に向けて練習しよう" to "Let's practice for the midterm exam"),
        "中間試験" to ("いざ、中間試験へ！" to "Here we go—to the midterm exam!"),
        "最終試験" to ("最終試験でトップを目指そう" to "Let's aim for #1 in the final exam"),
        "練習" to ("毎日欠かさず練習している" to "Practicing every day without fail"),
        "体力" to ("体力を温存しておこう" to "Let's conserve stamina"),
        "集中" to ("レッスンに集中しよう" to "Let's focus on the lesson"),
        "好調" to ("今日の調子は絶好調だ！" to "In peak condition today!"),
        "好印象" to ("観客に好印象を与えた" to "Made a great impression on the crowd"),
        "手札" to ("手札からスキルカードを選ぶ" to "Choose a skill card from your hand"),
        "学園" to ("初星学園へようこそ" to "Welcome to Hatsuboshi Academy"),
        "初星学園" to ("初星学園のアイドルを目指そう" to "Aim to become a Hatsuboshi idol"),
        "目標" to ("次の目標を決めよう" to "Let's set the next goal"),
        "成長" to ("少しずつ成長を感じる" to "Feeling myself grow bit by bit"),
        "経験" to ("この経験は必ず役に立つ" to "This experience will surely help"),
        "選択" to ("ベストな選択をしよう" to "Let's make the best choice"),
        "獲得" to ("新しいカードを獲得した" to "Earned a new card"),
        "結果" to ("結果を確認してみよう" to "Let's check the results"),
        "確認" to ("詳細を確認してください" to "Please check the details"),
        "変更" to ("衣装を変更できます" to "You can change outfits"),
        "開始" to ("レッスンを開始します" to "Starting the lesson"),
        "終了" to ("ターンを終了します" to "Ending the turn"),
        "完了" to ("プロデュースが完了した" to "Produce complete"),
        "準備" to ("ステージの準備はできた？" to "Are you ready for the stage?"),
        "参加" to ("コンテストに参加しよう" to "Let's enter the contest"),
        "挑戦" to ("もう一度挑戦してみよう" to "Let's challenge it one more time"),
        "応援" to ("いつも応援ありがとう！" to "Thanks for always cheering me on!"),
        "約束" to ("絶対に約束を守るよ" to "I'll definitely keep my promise"),
        "感謝" to ("感謝の気持ちを伝えたい" to "I want to express my gratitude"),
        "笑顔" to ("みんなの笑顔が見たい" to "I want to see everyone's smile"),
        "夢" to ("大きな夢を叶えよう" to "Let's make our big dream come true"),
        "声" to ("遠くまで声が届くように" to "So my voice reaches far away"),
        "心" to ("心を込めて歌います" to "I'll sing with all my heart"),
        "道" to ("自分の信じる道を進もう" to "Walk the path you believe in"),
        "力" to ("全力を出し切ろう！" to "Let's give it everything we've got!"),
        "人" to ("優しい人に囲まれている" to "Surrounded by kind people"),
        "日" to ("今日は大切な日だ" to "Today is an important day"),
        "今" to ("今できることに集中しよう" to "Focus on what you can do now"),
        "新" to ("新しい衣装を手に入れた" to "Got a brand new outfit"),
        "前" to ("前を向いて歩こう" to "Look forward and keep walking"),
        "後" to ("あと少しで達成できる" to "Just a little more to clear it"),
        "見" to ("ステージを見ていてね" to "Keep watching the stage"),
        "聞" to ("この曲を聞いてほしい" to "I want you to hear this song"),
        "話" to ("ゆっくり話をしよう" to "Let's have a calm talk"),
        "行" to ("次のステージへ行こう" to "Let's head to the next stage"),
        "来" to ("明日もまた来てね" to "Come again tomorrow too"),
        "作" to ("最高の思い出を作ろう" to "Let's make the best memories"),
        "使" to ("スキルカードを使おう" to "Let's use a skill card"),
        "知" to ("もっとあなたのことを知りたい" to "I want to know more about you"),
        "思" to ("きっとうまくいくと思う" to "I think it'll go well"),
        "勝" to ("絶対に勝ってみせる！" to "I'll definitely win!"),
        "強" to ("もっと強くなりたい" to "I want to become stronger"),
        "早" to ("早送りで進めることもできる" to "You can also fast-forward"),
        "好" to ("歌うことが大好きです" to "I love singing"),
        "楽" to ("ステージを楽しもう！" to "Let's enjoy the stage!"),
        "親愛度" to ("親愛度がアップした！" to "Bond level went up!"),
        "活動費" to ("活動費でアイテムを買おう" to "Buy items with activity funds"),
        "名刺" to ("名刺を編集してシェアしよう" to "Edit and share your profile card"),
        "特訓" to ("特訓してステータスを上げよう" to "Do special training to raise stats"),
        "授業" to ("次の授業でパラメータを伸ばそう" to "Boost stats in the next class"),
        "相談" to ("先生に相談してみよう" to "Let's consult the teacher"),
        "休む" to ("体力が低いときは休むのが大切" to "Resting is key when stamina is low"),
        "説" to ("新しい説を考えてみよう" to "Let's consider a new theory"),
        "線" to ("目線をカメラに合わせよう" to "Align your gaze with the camera"),
        "早送り" to ("早送りボタンでテンポよく進める" to "Advance briskly with fast-forward"),
        "料金" to ("入場料金を確認しよう" to "Let's check the admission fee"),
        "料" to ("授業料を払うのが大変です" to "Paying tuition is tough"),
        "世界" to ("この世界で一番輝きたい" to "I want to shine brightest in this world"),
        "言葉" to ("言葉にできないほど嬉しい" to "So happy words can't describe it"),
        "気持ち" to ("素直な気持ちを伝えよう" to "Share your honest feelings"),
        "意味" to ("この言葉の意味を調べよう" to "Let's look up this word's meaning"),
        "場所" to ("約束の場所で待っている" to "Waiting at the promised place"),
        "自分" to ("自分のペースで大丈夫" to "Your own pace is totally fine"),
        "一緒" to ("一緒に頂点を目指そう！" to "Let's aim for the top together!"),
        "大切" to ("一番大切なことを忘れない" to "Never forget what matters most"),
        "必要" to ("もう少し練習が必要だ" to "A bit more practice is needed"),
        "可能" to ("今の実力なら十分可能だ" to "Totally possible at your current level"),
        "現在" to ("現在のスコアを確認しよう" to "Let's check the current score"),
        "残り" to ("残りターンに気をつけて" to "Watch the remaining turns")
    )

    fun isMeaningfulMinedSentence(word: String, sentence: String): Boolean {
        val w = word.trim()
        val s = sentence.trim()
        if (w.isEmpty() || s.isEmpty()) return false
        if (s == w) return false
        return s.length >= w.length + 2
    }

    fun resolveForVocab(
        word: String,
        minedSentence: String,
        compoundFallback: (String) -> List<Triple<String, String, String>> = { emptyList() }
    ): ExampleSentenceInfo? {
        if (isMeaningfulMinedSentence(word, minedSentence)) {
            return ExampleSentenceInfo(
                japanese = minedSentence.trim(),
                english = "",
                isInGameMined = true
            )
        }

        CURATED[word]?.let { (jp, en) ->
            return ExampleSentenceInfo(japanese = jp, english = en, isInGameMined = false)
        }

        // For multi-char words not directly in curated map, check if any contained kanji has a curated sentence
        val compounds = compoundFallback(word)
        if (compounds.isNotEmpty()) {
            val formatted = compounds.take(2).joinToString(" · ") { (w, r, e) ->
                val shortEng = e.substringBefore(';').trim()
                if (shortEng.isNotBlank()) "$w ($r · $shortEng)" else "$w ($r)"
            }
            return ExampleSentenceInfo(
                japanese = "Usage: $formatted",
                english = "",
                isInGameMined = false
            )
        }
        return null
    }
}
