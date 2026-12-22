package com.contriblens.process;

import com.contriblens.process.rules.BranchRules;
import com.contriblens.process.rules.ContentRules;
import com.contriblens.process.rules.HygieneRules;
import com.contriblens.process.rules.InjectionRule;
import com.contriblens.process.rules.MessageRules;
import com.contriblens.process.rules.PracticeRules;
import com.contriblens.process.rules.ProtectedBranchRules;
import com.contriblens.process.rules.PullRequestRules;
import com.contriblens.process.rules.ReviewRules;
import com.contriblens.process.rules.SecretRule;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Cài đặt của các loại quy tắc trong danh mục. */
public final class Rules {

    private Rules() {
    }

    public static Map<String, Rule> all() {
        Map<String, Rule> m = new LinkedHashMap<>();
        for (Rule r : List.<Rule>of(
                new MessageRules.Format(), new MessageRules.Vague(), new MessageRules.Language(),
                new MessageRules.ReferencesIssue(),
                new BranchRules.Name(), new BranchRules.NameLength(), new BranchRules.Stale(), new BranchRules.Lifetime(),
                new ProtectedBranchRules.NoDirectCommit(), new ProtectedBranchRules.MergePolicy(),
                new ProtectedBranchRules.SyncMerge(), new ProtectedBranchRules.WipOnProtected(),
                new ContentRules.Size(), new ContentRules.MixedConcerns(), new ContentRules.ForbiddenPath(),
                new ContentRules.LargeBinary(), new SecretRule(),
                new HygieneRules.Timestamp(), new HygieneRules.Identity(),
                new PracticeRules.TestsWithCode(), new PracticeRules.FixStorm(), new PracticeRules.DeadlineCramming(),
                new PracticeRules.AiTrace(), new InjectionRule(),
                new PullRequestRules.Required(), new PullRequestRules.Approval(), new PullRequestRules.SelfMerge(),
                new PullRequestRules.Size(), new PullRequestRules.Description(), new PullRequestRules.LinksIssue(),
                new ReviewRules.RubberStamp(), new ReviewRules.MergeOnRed(), new ReviewRules.Latency(),
                new ReviewRules.Lifetime(), new ReviewRules.ForcePushAfterReview(), new ReviewRules.IssueAssigned())) {
            m.put(r.type(), r);
        }
        return m;
    }
}
