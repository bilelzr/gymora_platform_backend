package com.gymora.app;

import static com.gymora.app.support.Tokens.GYM_A;
import static com.gymora.app.support.Tokens.GYM_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.gymora.access.application.DefaultProfileSeeder;
import com.gymora.app.support.GymoraIntegrationTest;
import com.gymora.app.support.Tokens;
import com.gymora.security.capability.DefaultProfileGrants.DefaultProfile;
import com.gymora.security.jwt.GymoraAuthoritiesConverter;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@GymoraIntegrationTest
class FinanceTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    GymoraAuthoritiesConverter converter;

    @Autowired
    DefaultProfileSeeder seeder;

    RequestPostProcessor ownerA;
    RequestPostProcessor ownerB;
    LocalDate today;

    @BeforeEach
    void setUp() throws Exception {
        ownerA = Tokens.owner(GYM_A, converter);
        ownerB = Tokens.owner(GYM_B, converter);
        today = LocalDate.now(ZoneId.of("Africa/Tunis"));
        settings(ownerA, "DAILY", "SUNDAY", 0);
    }

    // ---------- cash ----------

    @Test
    void theCashShowsTodayAndEverythingSinceTheLastClosing() throws Exception {
        String before = cash(ownerA);
        Sale sale = sell(ownerA, 60_000, 60_000);
        String after = cash(ownerA);

        assertThat(num(after, "$.today.netMillimes") - num(before, "$.today.netMillimes")).isEqualTo(60_000);
        assertThat(num(after, "$.today.paymentCount") - num(before, "$.today.paymentCount")).isEqualTo(1);
        assertThat(num(after, "$.open.expectedMillimes") - num(before, "$.open.expectedMillimes")).isEqualTo(60_000);
        assertThat((String) JsonPath.read(after, "$.today.date")).isEqualTo(today.toString());
        assertThat((List<String>) JsonPath.read(after, "$.movements[*].receiptNumber")).contains(sale.receipt());
        assertThat((List<String>) JsonPath.read(after, "$.today.byStaff[*].name")).contains("owner-" + GYM_A);
    }

    @Test
    void closingComparesTheCountWithTheExpectedAmountAndStartsANewPeriod() throws Exception {
        settings(ownerA, "DAILY", "SUNDAY", 100_000); // till float 100 DT
        closeExactly(ownerA);

        sell(ownerA, 45_000, 45_000);
        String summary = cash(ownerA);
        assertThat(num(summary, "$.open.floatMillimes")).isEqualTo(100_000);
        assertThat(num(summary, "$.open.cashInMillimes")).isEqualTo(45_000);
        long expected = num(summary, "$.open.expectedMillimes");
        assertThat(expected).isEqualTo(145_000);

        // A difference needs a reason.
        mvc.perform(json(post("/api/v1/finance/closings"), closeJson(140_000, expected, null)).with(ownerA))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("error.closing_note_required"));
        // Money moved since the count: look again.
        mvc.perform(json(post("/api/v1/finance/closings"), closeJson(140_000, expected - 1, "x")).with(ownerA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("error.closing_changed"));

        mvc.perform(json(post("/api/v1/finance/closings"), closeJson(140_000, expected, "Rendu de monnaie")).with(ownerA))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.expectedMillimes").value(145_000))
                .andExpect(jsonPath("$.countedMillimes").value(140_000))
                .andExpect(jsonPath("$.differenceMillimes").value(-5_000))
                .andExpect(jsonPath("$.paymentCount").value(1))
                .andExpect(jsonPath("$.note").value("Rendu de monnaie"))
                .andExpect(jsonPath("$.closedByName").value("owner-" + GYM_A));

        String fresh = cash(ownerA);
        assertThat(num(fresh, "$.open.cashInMillimes")).isZero();
        assertThat(num(fresh, "$.open.expectedMillimes")).isEqualTo(100_000);
        assertThat((Integer) JsonPath.read(fresh, "$.open.lastClosing.differenceMillimes")).isEqualTo(-5_000);
        // Today's takings don't reset with a closing.
        assertThat(num(fresh, "$.today.receivedMillimes")).isGreaterThanOrEqualTo(45_000);

        mvc.perform(get("/api/v1/finance/closings").with(ownerA))
                .andExpect(jsonPath("$.items[0].differenceMillimes").value(-5_000));
    }

    @Test
    void voidingAClosedPaymentIsAMinusLineInTheCurrentPeriod() throws Exception {
        Sale sale = sell(ownerA, 60_000, 60_000);
        closeExactly(ownerA);

        mvc.perform(json(post("/api/v1/payments/{id}/void", sale.paymentId()), "{\"reason\":\"Erreur\"}").with(ownerA))
                .andExpect(status().isOk());
        String summary = cash(ownerA);
        assertThat(num(summary, "$.open.voidsMillimes")).isEqualTo(60_000);
        assertThat(num(summary, "$.open.voidCount")).isEqualTo(1);
        assertThat(num(summary, "$.open.expectedMillimes")).isEqualTo(-60_000);
        assertThat((String) JsonPath.read(summary, "$.movements[0].kind")).isEqualTo("VOID");
        assertThat((Integer) JsonPath.read(summary, "$.movements[0].amountMillimes")).isEqualTo(-60_000);
        // The closed period keeps its figures: the void lands in the current period, not in it.
        mvc.perform(get("/api/v1/finance/closings").with(ownerA))
                .andExpect(jsonPath("$.items[0].voidsMillimes").value(0))
                .andExpect(jsonPath("$.items[0].differenceMillimes").value(0));
    }

    @Test
    void theClosingRhythmComesFromTheGymsSettings() throws Exception {
        settings(ownerA, "WEEKLY", "SUNDAY", 0);
        mvc.perform(get("/api/v1/finance/cash").with(ownerA))
                .andExpect(jsonPath("$.schedule.frequency").value("WEEKLY"))
                .andExpect(jsonPath("$.schedule.weekday").value("SUNDAY"))
                .andExpect(jsonPath("$.schedule.nextDue").value(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).toString()));
        settings(ownerA, "MONTHLY", "SUNDAY", 0);
        mvc.perform(get("/api/v1/finance/cash").with(ownerA))
                .andExpect(jsonPath("$.schedule.nextDue").value(today.with(TemporalAdjusters.lastDayOfMonth()).toString()));

        mvc.perform(get("/api/v1/finance/settings").with(ownerA))
                .andExpect(jsonPath("$.closingFrequency").value("MONTHLY"));
        mvc.perform(json(put("/api/v1/finance/settings"), "{\"closingFrequency\":\"HOURLY\"}").with(ownerA))
                .andExpect(status().isBadRequest());
        // Gym B keeps its own defaults.
        mvc.perform(get("/api/v1/finance/settings").with(ownerB))
                .andExpect(jsonPath("$.closingFrequency").value("DAILY"))
                .andExpect(jsonPath("$.receiptName").value("Test Gym B"));
    }

    // ---------- receipts ----------

    @Test
    void aReceiptShowsWhatWasPaidBeforeAndWhatIsLeft() throws Exception {
        mvc.perform(json(put("/api/v1/finance/settings"), """
                {"closingFrequency":"DAILY","closingWeekday":"SUNDAY","floatMillimes":0,"receiptName":"Gym A Lac",
                 "receiptTaxId":"1234567/A/M/000","receiptFooter":"Merci !","receiptFormat":"A4"}""").with(ownerA))
                .andExpect(status().isOk());
        Sale sale = sell(ownerA, 150_000, 100_000);
        String second = mvc.perform(json(post("/api/v1/subscriptions/{id}/payments", sale.subscriptionId()),
                        "{\"amountMillimes\":30000}").with(ownerA))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        mvc.perform(get("/api/v1/finance/receipts/{id}", (String) JsonPath.read(second, "$.id")).with(ownerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gym.name").value("Gym A Lac"))
                .andExpect(jsonPath("$.gym.taxId").value("1234567/A/M/000"))
                .andExpect(jsonPath("$.gym.format").value("A4"))
                .andExpect(jsonPath("$.payment.amountMillimes").value(30_000))
                .andExpect(jsonPath("$.payment.paidBeforeMillimes").value(100_000))
                .andExpect(jsonPath("$.payment.remainingAfterMillimes").value(20_000))
                .andExpect(jsonPath("$.payment.member.memberNumber").isNotEmpty());
        mvc.perform(get("/api/v1/finance/receipts/{id}", (String) JsonPath.read(second, "$.id")).with(ownerB))
                .andExpect(status().isNotFound());
    }

    // ---------- reports ----------

    @Test
    void theMonthlyReportCountsCashSalesAndRenewals() throws Exception {
        String before = report(ownerA);
        String planName = "Rapport " + suffix();
        String planId = plan(ownerA, planName, 50_000);
        String memberId = member(ownerA);
        sell(ownerA, memberId, planId, 50_000);              // new
        sell(ownerA, memberId, planId, 20_000);              // renewal, 30 DT left to pay
        String after = report(ownerA);

        assertThat(num(after, "$.collectedMillimes") - num(before, "$.collectedMillimes")).isEqualTo(70_000);
        assertThat(num(after, "$.salesCount") - num(before, "$.salesCount")).isEqualTo(2);
        assertThat(num(after, "$.newCount") - num(before, "$.newCount")).isEqualTo(1);
        assertThat(num(after, "$.renewalCount") - num(before, "$.renewalCount")).isEqualTo(1);
        assertThat(num(after, "$.unpaidMillimes") - num(before, "$.unpaidMillimes")).isEqualTo(30_000);
        assertThat((String) JsonPath.read(after, "$.month")).isEqualTo(YearMonth.from(today).toString());
        assertThat((List<?>) JsonPath.read(after, "$.collectedPerMonth")).hasSize(12);
        assertThat((String) JsonPath.read(after, "$.collectedPerMonth[11].month")).isEqualTo(YearMonth.from(today).toString());
        assertThat((List<String>) JsonPath.read(after, "$.salesByPlan[*].name")).contains(planName);

        mvc.perform(get("/api/v1/finance/reports/monthly").param("month", YearMonth.from(today).plusMonths(1).toString()).with(ownerA))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("error.report_future_month"));
    }

    @Test
    void exportsAreCsvFilesExcelOpensInTheUsersLanguage() throws Exception {
        Sale sale = sell(ownerA, 60_500, 60_500);
        byte[] body = mvc.perform(get("/api/v1/finance/reports/export").param("kind", "PAYMENTS").with(ownerA))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("text/csv")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("gymora-paiements-")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(body[0]).isEqualTo((byte) 0xEF); // byte-order mark for Excel
        String csv = new String(body, StandardCharsets.UTF_8);
        assertThat(csv).contains("Reçu;Date;Heure").contains(sale.receipt()).contains("60,500");

        String english = mvc.perform(get("/api/v1/finance/reports/export").param("kind", "UNPAID")
                        .header("Accept-Language", "en").with(ownerA))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(english).contains("Sold on,Member no.");
    }

    // ---------- tenancy and capabilities ----------

    @Test
    void eachGymOnlySeesItsOwnCash() throws Exception {
        Sale sale = sell(ownerA, 60_000, 60_000);
        String b = cash(ownerB);
        assertThat((List<String>) JsonPath.read(b, "$.movements[*].receiptNumber")).doesNotContain(sale.receipt());
        mvc.perform(get("/api/v1/finance/closings").with(ownerB))
                .andExpect(jsonPath("$.items[*].closedByName", not(hasItem("owner-" + GYM_A))));
    }

    @Test
    void receptionistsCountAndCloseButOnlyManagersSeeReportsAndSettings() throws Exception {
        RequestPostProcessor receptionist = staffWith(seeder.grantsFor(DefaultProfile.RECEPTIONIST).toArray(String[]::new));
        String summary = mvc.perform(get("/api/v1/finance/cash").with(receptionist))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long expected = num(summary, "$.open.expectedMillimes");
        mvc.perform(json(post("/api/v1/finance/closings"),
                        closeJson(Math.max(0, expected), null, expected < 0 ? "Annulations" : null)).with(receptionist))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/finance/closings").with(receptionist)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/finance/reports/monthly").with(receptionist)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/finance/reports/export").param("kind", "SALES").with(receptionist)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/finance/settings").with(receptionist)).andExpect(status().isForbidden());

        RequestPostProcessor trainer = staffWith(seeder.grantsFor(DefaultProfile.TRAINER).toArray(String[]::new));
        mvc.perform(get("/api/v1/finance/cash").with(trainer)).andExpect(status().isForbidden());
    }

    @Test
    void startingProfilesGetFinanceCapabilitiesAndTheCatalogNamesTheModule() throws Exception {
        assertThat(seeder.grantsFor(DefaultProfile.MANAGER))
                .contains("finance.cash.read", "finance.cash.close", "finance.closing.read", "finance.report.read",
                        "finance.settings.manage");
        assertThat(seeder.grantsFor(DefaultProfile.RECEPTIONIST))
                .contains("finance.cash.read", "finance.cash.close")
                .doesNotContain("finance.report.read", "finance.settings.manage", "finance.closing.read");
        assertThat(seeder.grantsFor(DefaultProfile.TRAINER)).noneMatch(key -> key.startsWith("finance."));
        mvc.perform(get("/api/v1/capabilities").with(ownerA))
                .andExpect(jsonPath("$[?(@.module=='finance')].label", contains("Finances")));
    }

    // ---------- helpers ----------

    private record Sale(String subscriptionId, String paymentId, String receipt) {
    }

    private void settings(RequestPostProcessor as, String frequency, String weekday, long floatMillimes) throws Exception {
        mvc.perform(json(put("/api/v1/finance/settings"), """
                {"closingFrequency":"%s","closingWeekday":"%s","floatMillimes":%d,"receiptFormat":"TICKET"}"""
                .formatted(frequency, weekday, floatMillimes)).with(as)).andExpect(status().isOk());
    }

    private String cash(RequestPostProcessor as) throws Exception {
        return mvc.perform(get("/api/v1/finance/cash").with(as))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String report(RequestPostProcessor as) throws Exception {
        return mvc.perform(get("/api/v1/finance/reports/monthly").with(as))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void closeExactly(RequestPostProcessor as) throws Exception {
        long expected = num(cash(as), "$.open.expectedMillimes");
        mvc.perform(json(post("/api/v1/finance/closings"), closeJson(Math.max(0, expected), expected,
                expected < 0 ? "Annulations" : null)).with(as)).andExpect(status().isCreated());
    }

    private static String closeJson(long counted, Long expectedSeen, String note) {
        return "{\"countedMillimes\":%d,\"expectedMillimes\":%s,\"note\":%s}"
                .formatted(counted, expectedSeen == null ? "null" : expectedSeen.toString(),
                        note == null ? "null" : "\"" + note + "\"");
    }

    private Sale sell(RequestPostProcessor as, long price, long payNow) throws Exception {
        return sell(as, member(as), plan(as, "Caisse " + suffix(), price), payNow);
    }

    private Sale sell(RequestPostProcessor as, String memberId, String planId, long payNow) throws Exception {
        String body = mvc.perform(json(post("/api/v1/members/{id}/subscriptions", memberId),
                        "{\"planId\":\"%s\",\"paymentMillimes\":%d}".formatted(planId, payNow)).with(as))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String paymentId = payNow > 0 ? JsonPath.read(body, "$.payment.id") : null;
        String receipt = payNow > 0 ? JsonPath.read(body, "$.payment.receiptNumber") : null;
        return new Sale(JsonPath.read(body, "$.subscription.id"), paymentId, receipt);
    }

    private String plan(RequestPostProcessor as, String name, long price) throws Exception {
        String body = mvc.perform(json(post("/api/v1/plans"),
                        "{\"name\":\"%s\",\"durationValue\":1,\"durationUnit\":\"MONTH\",\"priceMillimes\":%d,\"maxFreezeDays\":0}"
                                .formatted(name, price)).with(as))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private String member(RequestPostProcessor as) throws Exception {
        String phone = "9" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
        String body = mvc.perform(json(post("/api/v1/members"),
                        "{\"firstName\":\"Caisse\",\"lastName\":\"Test%s\",\"phone\":\"%s\"}".formatted(suffix(), phone)).with(as))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private RequestPostProcessor staffWith(String... capabilities) throws Exception {
        String caps = capabilities.length == 0 ? "" : "\"" + String.join("\",\"", capabilities) + "\"";
        String profile = mvc.perform(json(post("/api/v1/profiles"),
                        "{\"name\":\"Test %s\",\"capabilities\":[%s]}".formatted(UUID.randomUUID(), caps)).with(ownerA))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String staff = mvc.perform(json(post("/api/v1/staff"),
                        "{\"email\":\"%s@gym.tn\",\"firstName\":\"T\",\"lastName\":\"R\",\"profileIds\":[\"%s\"]}"
                                .formatted(UUID.randomUUID(), JsonPath.read(profile, "$.id"))).with(ownerA))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return Tokens.staff(JsonPath.read(staff, "$.userId"), GYM_A, converter);
    }

    private static long num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
