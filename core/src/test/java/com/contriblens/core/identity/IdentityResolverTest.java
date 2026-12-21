package com.contriblens.core.identity;

import com.contriblens.core.git.Person;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdentityResolverTest {

    private static final Person AN_SCHOOL = new Person("Nguyễn Văn An", "an@fpt.edu.vn");
    private static final Person AN_HOME = new Person("Nguyen Van An", "an.nguyen@gmail.com");
    private static final Person AN_GITHUB = new Person("an", "12345+annguyen@users.noreply.github.com");
    private static final Person BINH = new Person("Binh", "binh@fpt.edu.vn");

    @Test
    void aliasesWinAndAcceptEmailsAndGitHubLogins() {
        Aliases aliases = Aliases.parse("""
                # nhóm 3
                Nguyễn Văn An = AN@fpt.edu.vn, @annguyen
                """);
        IdentityResolver r = IdentityResolver.build(List.of(AN_SCHOOL, AN_GITHUB, BINH), aliases, false);

        Member an = r.resolve(AN_SCHOOL);
        assertEquals("alias:Nguyễn Văn An", an.id());
        assertEquals("Nguyễn Văn An", an.displayName());
        assertEquals(an, r.resolve(AN_GITHUB));
        assertNotEquals(an, r.resolve(BINH));
        assertEquals(2, r.identities().size());
    }

    @Test
    void mergesSameNameIgnoringVietnameseDiacriticsAndRecordsIt() {
        IdentityResolver r = IdentityResolver.build(List.of(AN_SCHOOL, AN_HOME, AN_HOME, BINH), Aliases.empty(), true);

        assertEquals(r.resolve(AN_SCHOOL), r.resolve(AN_HOME));
        assertEquals("Nguyen Van An", r.resolve(AN_SCHOOL).displayName(), "tên xuất hiện nhiều nhất");
        assertEquals(1, r.notes().size());
        assertTrue(r.notes().get(0).contains("an@fpt.edu.vn"));
    }

    @Test
    void doesNotMergeByNameWhenDisabledOrWhenDeclaredDifferently() {
        assertNotEquals(IdentityResolver.build(List.of(AN_SCHOOL, AN_HOME), Aliases.empty(), false).resolve(AN_SCHOOL),
                IdentityResolver.build(List.of(AN_SCHOOL, AN_HOME), Aliases.empty(), false).resolve(AN_HOME));

        Aliases aliases = Aliases.parse("An (K17) = an@fpt.edu.vn");
        IdentityResolver r = IdentityResolver.build(List.of(AN_SCHOOL, AN_HOME), aliases, true);
        assertNotEquals(r.resolve(AN_SCHOOL), r.resolve(AN_HOME), "người đã khai báo không bị gộp theo tên");
    }

    @Test
    void usesGitHubLoginFromNoreplyEmail() {
        Person sameLoginOtherId = new Person("An N.", "annguyen@users.noreply.github.com");
        IdentityResolver r = IdentityResolver.build(List.of(AN_GITHUB, sameLoginOtherId), Aliases.empty(), false);
        assertEquals("@annguyen", r.resolve(AN_GITHUB).id());
        assertEquals(r.resolve(AN_GITHUB), r.resolve(sameLoginOtherId));
    }

    @Test
    void findsMembersByGitHubLogin() {
        Aliases aliases = Aliases.parse("Binh = binh@fpt.edu.vn, @binh-dev\nChi = @chi\n");
        IdentityResolver r = IdentityResolver.build(List.of(AN_GITHUB, BINH), aliases, false);
        assertEquals(r.resolve(AN_GITHUB), r.byLogin("AnNguyen").orElseThrow());
        assertEquals(r.resolve(BINH), r.byLogin("binh-dev").orElseThrow());
        assertEquals("alias:Chi", r.byLogin("chi").orElseThrow().id(), "khai báo nhưng chưa commit lần nào");
        assertTrue(r.byLogin("thay-giao").isEmpty());
        assertTrue(r.known(BINH).isPresent());
        assertTrue(r.known(new Person("Binh", "binh@laptop")).isEmpty());
    }

    @Test
    void flagsBots() {
        Person bot = new Person("dependabot[bot]", "49699333+dependabot[bot]@users.noreply.github.com");
        IdentityResolver r = IdentityResolver.build(List.of(bot, BINH), Aliases.empty(), true);
        assertTrue(r.resolve(bot).bot());
        assertFalse(r.resolve(BINH).bot());
    }

    @Test
    void rejectsMalformedAliasLines() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Aliases.parse("An an@x.vn"));
        assertTrue(e.getMessage().contains("Dòng 1"));
        assertThrows(IllegalArgumentException.class, () -> Aliases.parse("An = a@x.vn\nBinh = a@x.vn"));
    }

    @Test
    void parsesCoAuthorTrailers() {
        String message = """
                feat: add cart

                Paired on the checkout flow.

                Co-authored-by: Binh <binh@fpt.edu.vn>
                co-authored-by: Chi Tran <chi@fpt.edu.vn>
                Co-authored-by: Binh <binh@fpt.edu.vn>
                """;
        assertEquals(List.of(new Person("Binh", "binh@fpt.edu.vn"), new Person("Chi Tran", "chi@fpt.edu.vn")),
                CoAuthors.parse(message));
        assertTrue(CoAuthors.parse("fix: typo").isEmpty());
    }
}
