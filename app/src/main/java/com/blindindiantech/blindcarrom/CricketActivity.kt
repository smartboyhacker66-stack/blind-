package com.blindindiantech.blindcarrom

import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.random.Random

/** Offline hand cricket against the computer. One wicket ends an innings. */
class CricketActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var score: TextView
    private lateinit var pad: LinearLayout
    private var userBats = true
    private var inningsNo = 1
    private var runs = 0
    private var balls = 0
    private var target = -1
    private val maxBalls = 36

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        status = TextView(this).apply { textSize = 20f; gravity = Gravity.CENTER }
        score = TextView(this).apply { textSize = 18f; gravity = Gravity.CENTER }
        pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(status)
        root.addView(score)
        root.addView(ScrollView(this).apply { addView(pad) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        title = "Hand Cricket"
        askToss()
    }

    private fun say(s: String) {
        status.text = s
        TtsRouter.speak("game", s, true)
    }

    private fun button(label: String, desc: String, onTap: () -> Unit): Button =
        Button(this).apply {
            text = label
            contentDescription = desc
            minimumHeight = 96
            setOnClickListener { Sfx.play("ding", 0.5f); onTap() }
        }

    private fun refreshScore() {
        score.text = "Innings $inningsNo. Runs $runs. Balls $balls" + (if (target >= 0) ". Target ${target + 1}" else "")
    }

    private fun askToss() {
        inningsNo = 1; runs = 0; balls = 0; target = -1
        pad.removeAllViews()
        say("Toss time. Press toss to decide who bats first.")
        refreshScore()
        pad.addView(button("Toss", "Toss the coin") { tossResult() })
    }

    private fun tossResult() {
        pad.removeAllViews()
        if (Random.nextBoolean()) {
            say("You won the toss. Choose bat or bowl.")
            pad.addView(button("Bat first", "Bat first") { startInnings(true) })
            pad.addView(button("Bowl first", "Bowl first") { startInnings(false) })
        } else {
            val computerBats = Random.nextBoolean()
            say("Computer won the toss and chose to " + (if (computerBats) "bat" else "bowl") + " first.")
            pad.addView(button("Continue", "Continue") { startInnings(!computerBats) })
        }
    }

    private fun startInnings(batting: Boolean) {
        userBats = batting
        runs = 0; balls = 0
        say("Innings $inningsNo. " + (if (userBats) "You are batting." else "You are bowling."))
        refreshScore()
        showPad()
    }

    private fun showPad() {
        pad.removeAllViews()
        for (n in 1..6) {
            pad.addView(button("$n", (if (userBats) "Bat " else "Bowl ") + n) { playBall(n) })
        }
    }

    private fun playBall(userNum: Int) {
        val compNum = Random.nextInt(1, 7)
        balls++
        if (userBats) {
            if (userNum == compNum) { say("Out! You played $userNum and computer bowled $compNum."); endInnings(); return }
            runs += userNum
            say("You scored $userNum. Computer bowled $compNum.")
        } else {
            if (userNum == compNum) { say("Out! Computer played $compNum and you bowled $userNum."); endInnings(); return }
            runs += compNum
            say("Computer scored $compNum. You bowled $userNum.")
        }
        refreshScore()
        if (inningsNo == 2 && runs > target) { endGame(); return }
        if (balls >= maxBalls) { endInnings(); return }
    }

    private fun endInnings() {
        refreshScore()
        if (inningsNo == 1) {
            target = runs
            inningsNo = 2
            pad.removeAllViews()
            say("First innings over. Score $runs. Target is ${target + 1}.")
            pad.addView(button("Start second innings", "Start second innings") { startInnings(!userBats) })
        } else {
            endGame()
        }
    }

    private fun endGame() {
        val chaserIsUser = userBats
        val result = when {
            runs > target -> if (chaserIsUser) "You win the match!" else "Computer wins the match."
            runs == target -> "It is a tie."
            else -> if (chaserIsUser) "Computer wins the match." else "You win the match!"
        }
        pad.removeAllViews()
        say("Match over. $result Final score $runs against target ${target + 1}.")
        pad.addView(button("Play again", "Play again") { askToss() })
        pad.addView(button("Back to menu", "Back to menu") { finish() })
    }
}