package app.mailtracker.common.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CompanyNamesTest {

    @Test
    void keyIgnoresCaseLegalSuffixesAndPunctuation() {
        assertThat(CompanyNames.key("Ultra Aluminium (Pvt) Ltd")).isEqualTo("ultra aluminium");
        assertThat(CompanyNames.key("ULTRA ALUMINIUM")).isEqualTo("ultra aluminium");
        assertThat(CompanyNames.key("The Acme Company, Inc.")).isEqualTo("acme");
        assertThat(CompanyNames.key("IFS R&D")).isEqualTo("ifs r and d");
        assertThat(CompanyNames.key("Café Noir")).isEqualTo("cafe noir");
        assertThat(CompanyNames.key("3CS")).isEqualTo("3cs");
    }

    @Test
    void keyKeepsANameThatIsOnlyASuffix() {
        assertThat(CompanyNames.key("Company")).isEqualTo("company");
        assertThat(CompanyNames.key("!!!")).isEqualTo("!!!");
    }

    @Test
    void compatibleNamesShareTheirFirstWord() {
        assertThat(CompanyNames.compatible("3cs", "3cs technologies")).isTrue();
        assertThat(CompanyNames.compatible("3cs", "3cs lk")).isTrue();
        assertThat(CompanyNames.compatible("client a", "client b")).isTrue(); // why the domain must match too
        assertThat(CompanyNames.compatible("dialog", "mobitel")).isFalse();
    }

    @Test
    void companyDomainDropsSendingSubdomains() {
        assertThat(CompanyNames.companyDomain("careers@3cs.lk")).contains("3cs.lk");
        assertThat(CompanyNames.companyDomain("Jobs <noreply@careers.acme.co.uk>")).contains("acme.co.uk");
        assertThat(CompanyNames.companyDomain("hr@mail.wso2.com")).contains("wso2.com");
    }

    @Test
    void sharedDomainsSayNothingAboutTheCompany() {
        assertThat(CompanyNames.companyDomain("someone@gmail.com")).isEmpty();
        assertThat(CompanyNames.companyDomain("jobs-noreply@linkedin.com")).isEmpty();
        assertThat(CompanyNames.companyDomain("acme@myworkday.com")).isEmpty();
        assertThat(CompanyNames.companyDomain("no-reply@us.greenhouse-mail.io")).isEmpty();
        assertThat(CompanyNames.companyDomain("calendar-notification@google.com")).isEmpty();
        assertThat(CompanyNames.companyDomain("not-an-address")).isEmpty();
        assertThat(CompanyNames.companyDomain(null)).isEmpty();
    }

    @Test
    void sourceComesFromTheSender() {
        assertThat(CompanyNames.source("jobs-noreply@linkedin.com")).isEqualTo("LINKEDIN");
        assertThat(CompanyNames.source("acme@myworkday.com")).isEqualTo("WORKDAY");
        assertThat(CompanyNames.source("careers@3cs.lk")).isEqualTo("DIRECT");
        assertThat(CompanyNames.source(null)).isEqualTo("DIRECT");
    }
}
