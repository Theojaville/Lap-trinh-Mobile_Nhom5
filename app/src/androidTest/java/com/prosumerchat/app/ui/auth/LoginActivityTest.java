package com.prosumerchat.app.ui.auth;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.typeText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.prosumerchat.app.R;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Espresso: màn đăng nhập hiển thị đủ ô nhập và nhận text người dùng gõ. */
@RunWith(AndroidJUnit4.class)
public class LoginActivityTest {

    @Rule
    public ActivityScenarioRule<LoginActivity> rule = new ActivityScenarioRule<>(LoginActivity.class);

    @Test
    public void loginForm_isDisplayedAndAcceptsInput() {
        onView(withId(R.id.btnLogin)).check(matches(isDisplayed()));

        onView(withId(R.id.etIdentifier)).perform(typeText("demo@prosumer.chat"), closeSoftKeyboard());
        onView(withId(R.id.etPassword)).perform(typeText("secret123"), closeSoftKeyboard());

        onView(withId(R.id.etIdentifier)).check(matches(withText("demo@prosumer.chat")));
    }
}
