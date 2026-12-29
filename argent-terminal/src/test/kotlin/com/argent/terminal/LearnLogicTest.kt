package com.argent.terminal

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import java.io.File

class LearnLogicTest :
    StringSpec({
        fun lesson(
            level: Int,
            completed: Boolean,
        ) = UiLesson("l$level$completed", "basics", level, "t", "s", 3, 5, completed, null)

        val item = WrongItem("lesson", "q1", "?", listOf("a", "b"), 0)

        "bundled catalogue loads and grades a full answer sheet as passed" {
            LocalLessons.all.shouldNotBeEmpty()
            val first = LocalLessons.all.first()
            val answers = first.questions.associate { it.id to it.correctIndex }
            gradeLocal(first, answers, false).score shouldBe 100
        }

        "a failed quiz fills the notebook and a later pass clears it" {
            val first = LocalLessons.all.first()
            val detail = localDetail(first, false, LearnState())
            val failed = applyResult(LearnState(), detail, gradeLocal(first, emptyMap(), false), now = 1L)
            failed.wrong.size shouldBe first.questions.size
            failed.done.keys.shouldBeEmpty()
            val answers = first.questions.associate { it.id to it.correctIndex }
            val passed = applyResult(failed, detail, gradeLocal(first, answers, false), now = 2L)
            passed.wrong.shouldBeEmpty()
            passed.done[first.id] shouldBe 100
        }

        "spaced repetition moves a correct answer forward and resets a miss" {
            val start = LearnState(wrong = listOf(item))
            val correct = reviewResult(start, item, true, now = 0L).wrong.single()
            correct.box shouldBe 1
            correct.due shouldBe LEARN_DAY_MS
            reviewResult(start, correct, false, now = 0L).wrong.single().box shouldBe 0
            reviewResult(start, item.copy(box = 5), true, now = 0L).wrong.shouldBeEmpty()
        }

        "a level unlocks at sixty percent of the previous one" {
            val two = List(2) { lesson(1, true) }
            levelUnlocked(two + List(3) { lesson(1, false) }, 2) shouldBe false
            levelUnlocked(two + lesson(1, true) + List(2) { lesson(1, false) }, 2) shouldBe true
        }

        "progress survives a save and load" {
            val file = File.createTempFile("learn", ".json").apply { deleteOnExit() }
            val state = LearnState(done = mapOf("a" to 90), wrong = listOf(item))
            LearnStore(file).save(state)
            LearnStore(file).load() shouldBe state
        }
    })
