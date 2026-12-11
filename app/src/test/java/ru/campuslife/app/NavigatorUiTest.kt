package ru.campuslife.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import android.content.Intent
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class NavigatorUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun feedSearchShowsMatchingNews() {
        compose.onNodeWithText("Наука Самары").assertExists()
        compose.onNodeWithText("Поиск по названию или теме").performTextInput("трения")
        compose.onNodeWithTag("feedList").performScrollToNode(hasText("В вузе разработали систему для испытаний машин трения"))
        compose.onNodeWithText("В вузе разработали систему для испытаний машин трения")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("О публикации").assertExists()
        compose.onNodeWithText("Открыть первоисточник ↗").performSemanticsAction(SemanticsActions.OnClick)
        val intent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://samgtu.ru/news/view/v-vuze-razrabotali-informacionno-izmeritelnuyu-sistemu-dlya-mashin-treniya", intent.data.toString())
    }

    @Test fun filtersAndSearchWorkTogether() {
        compose.onNodeWithTag("topicFilters").performScrollToNode(hasText("Технологии"))
        compose.onNode(hasText("Технологии") and hasAnyAncestor(hasTestTag("topicFilters")))
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("universityFilters").performScrollToNode(hasText("СамГМУ"))
        compose.onNode(hasText("СамГМУ") and hasAnyAncestor(hasTestTag("universityFilters")))
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Ничего не найдено").assertDoesNotExist()
        compose.onNodeWithTag("topicFilters").performScrollToNode(hasText("Медицина"))
        compose.onNode(hasText("Медицина") and hasAnyAncestor(hasTestTag("topicFilters")))
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Поиск по названию или теме").performTextInput("навигации")
        compose.onNodeWithTag("feedList").performScrollToNode(hasText("В СамГМУ разработали способ планирования операций с помощью навигации"))
        compose.onNodeWithText("В СамГМУ разработали способ планирования операций с помощью навигации").assertExists()
        compose.onNodeWithText("В вузе разработали систему для испытаний машин трения").assertDoesNotExist()
    }

    @Test fun bundledFeedContainsRecentNewsFromThreeUniversities() {
        val today = java.time.LocalDate.of(2026, 12, 10)
        val all = mergeNews(publications + archivedEventSnapshot + NewsRepository.loadSnapshot(compose.activity), emptyList())
        val universities = all.filter { !it.isEvent && !isArchivedPublication(it, today) && !isExpiredPublication(it, today) }.map { it.university }.toSet()
        assertEquals(setOf("Самарский университет", "СамГМУ", "Самарский политех"), universities)
    }

    @Test fun dateSortOffersLatestWithoutEarliest() {
        compose.onNodeWithText("Для вас ▾").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Сначала ранние даты").assertDoesNotExist()
        compose.onNodeWithText("Ближайшие события").assertExists()
        compose.onNodeWithText("Сначала поздние даты").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Поздние даты ▾").assertExists()
    }

    @Test fun archiveShowsBundledPastEvents() {
        compose.onNodeWithText("Архив").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("feedList").performScrollToNode(hasText("VIII международная научная конференция «Эволюция и трансформация дискурсов»"))
        compose.onNodeWithText("VIII международная научная конференция «Эволюция и трансформация дискурсов»").assertExists()
    }

    @Test fun favoriteSurvivesActivityRecreation() {
        compose.onNodeWithText("Поиск по названию или теме").performTextInput("трения")
        compose.onNodeWithTag("feedList").performScrollToNode(hasText("В вузе разработали систему для испытаний машин трения"))
        compose.onNodeWithText("В вузе разработали систему для испытаний машин трения")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithContentDescription("Добавить в избранное").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithContentDescription("Убрать из избранного").assertExists()
        compose.runOnUiThread { compose.activity.recreate() }
        compose.onNodeWithContentDescription("Убрать из избранного").assertExists()
    }
}
