package com.studybuddy.app

import org.junit.Assume.assumeTrue
import org.junit.rules.TestRule
import org.junit.runners.model.Statement

/** Check explicit opt-in before Compose launches any Activity or window for a skipped scenario. */
internal fun optInComposeRule(compose: () -> TestRule, enabled: () -> Boolean): TestRule = TestRule { base, description ->
    object : Statement() {
        override fun evaluate() {
            assumeTrue(enabled())
            compose().apply(base, description).evaluate()
        }
    }
}