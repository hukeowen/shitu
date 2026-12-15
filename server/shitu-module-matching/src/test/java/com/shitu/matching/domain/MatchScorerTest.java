package com.shitu.matching.domain;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.shitu.common.enums.DormType;
import com.shitu.common.enums.JobType;
import com.shitu.common.enums.LatestArrival;
import com.shitu.common.enums.MealType;
import com.shitu.common.enums.OvertimeReq;
import com.shitu.common.enums.PhysicalLevel;
import com.shitu.common.enums.ShiftType;
import com.shitu.common.enums.StandType;
import com.shitu.matching.domain.MatchProfile.Accept;
import com.shitu.matching.domain.MatchProfile.AvailableTime;
import com.shitu.matching.domain.MatchProfile.CommuteAccept;
import com.shitu.matching.domain.MatchProfile.Condition;
import com.shitu.matching.domain.MatchProfile.Flags;
import com.shitu.matching.domain.MatchProfile.LivingPlan;
import com.shitu.matching.domain.MatchProfile.RelocateAccept;
import com.shitu.matching.domain.MatchScorer.FilterReason;
import com.shitu.matching.domain.MatchScorer.Level;
import com.shitu.matching.domain.MatchScorer.Scored;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** 打分规则 v2（D-65）：硬过滤、软打分各分支、运营微调、默认策略、排序展示、理由与风险提示、旧版画像兼容。 */
class MatchScorerTest {

    /** 种子数据里的 v1 引擎参数（旧字段名，其它测试也用它算岗位权重）。 */
    static EngineConfig cfg;
    /** 迁移 V1_7_8 生成的 v2 引擎参数。 */
    static EngineConfig cfg2;
    static final ObjectMapper JSON = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);

    /** 直接解析迁移脚本里的 JSON，保证代码与库里的配置结构一致：v2 = v1 的参数按 V1_7_8 的 JSON_SET 改写。 */
    @BeforeAll
    static void loadSeedConfig() throws Exception {
        String seed = Files.readString(Path.of("../shitu-app/src/main/resources/db/migration/V1_0_7__seed.sql"), StandardCharsets.UTF_8);
        int start = seed.indexOf("(1, 'ACTIVE', '") + "(1, 'ACTIVE', '".length();
        int end = seed.indexOf("', 'SYSTEM'", start);
        String v1 = seed.substring(start, end);
        cfg = JSON.readValue(v1, EngineConfig.class);

        String sql = Files.readString(Path.of("../shitu-app/src/main/resources/db/migration/V1_7_8__quiz_v3.sql"), StandardCharsets.UTF_8);
        ObjectNode node = (ObjectNode) JSON.readTree(v1);
        for (String key : List.of("factorWeights", "adjust")) {
            Matcher m = Pattern.compile("'\\$\\." + key + "', CAST\\('(\\{[^']*\\})' AS JSON\\)").matcher(sql);
            assertThat(m.find()).as(key).isTrue();
            node.set(key, JSON.readTree(m.group(1)));
        }
        for (String key : List.of("displayThreshold", "resultCount", "maxPerProject", "levelHigh", "levelMedium")) {
            Matcher m = Pattern.compile("'\\$\\." + key + "', (\\d+)").matcher(sql);
            assertThat(m.find()).as(key).isTrue();
            node.put(key, Integer.parseInt(m.group(1)));
        }
        cfg2 = JSON.treeToValue(node, EngineConfig.class);
    }

    // ------------------------------------------------------------------ 构造辅助

    /** 默认画像：做过电子厂、没有排除、底线 5001、住苏州昆山、60 分钟内、30 岁、六项都接受、住宿舍、随时到岗。 */
    static MatchProfile profile(Consumer<MatchProfile.Builder> f) {
        MatchProfile.Builder b = new MatchProfile.Builder();
        b.jobHistory = List.of(JobType.ELECTRONICS);
        b.lastSalaryRange = "R5000_6000";
        b.salaryFloorMin = 5001;
        b.salaryFloorMax = 6000;
        b.currentArea = new MatchProfile.Area("江苏省", "苏州市", "昆山市", null);
        b.commuteAccept = CommuteAccept.WITHIN_60MIN;
        b.age = 30;
        for (Condition c : Condition.values()) {
            b.set(c, Accept.ACCEPT);
        }
        b.livingPlan = LivingPlan.DORM;
        b.availableTime = AvailableTime.ANYTIME;
        f.accept(b);
        return b.build();
    }

    static MatchProfile profile() {
        return profile(b -> {
        });
    }

    /**
     * 默认岗位：电子厂、苏州昆山、到手 5500–6800（中值 6150）、白班、站坐结合、体力中等、偶尔加班、有宿舍、急招、
     * 名额 10、诚信分 80、挂岗 0 天、核实投诉 1 次 → 运营微调合计 −1 … 这里把投诉设成 0 并在需要时单独调。
     */
    static JobCandidate job(String id, String company, Consumer<JobCandidate.Builder> f) {
        JobCandidate.Builder b = JobCandidate.builder(id, company);
        b.projectId = "P-" + company;
        b.title = "SMT 操作工";
        b.province = "江苏";
        b.city = "苏州";
        b.district = "昆山";
        b.jobTags = List.of(JobType.ELECTRONICS);
        b.salaryMin = bd(5500);
        b.salaryMax = bd(6800);
        b.shift = ShiftType.DAY;
        b.standType = StandType.MIXED;
        b.physicalLevel = PhysicalLevel.MEDIUM;
        b.overtimeReq = OvertimeReq.OCCASIONAL;
        b.dormType = DormType.PROVIDED_FREE;
        b.mealType = MealType.FREE_MEAL;
        b.latestArrival = LatestArrival.ANYTIME;
        b.quotaRemaining = 10;
        b.companyCreditScore = 80;
        // 诚信分 80（不加不减）+ 核实投诉 1 次（−1）+ 挂岗 40 天（+1）→ 微调合计 0，便于单看六项得分
        b.complaintVerified = 1;
        b.postedDays = 40;
        f.accept(b);
        return b.build();
    }

    static JobCandidate job(String id, String company) {
        return job(id, company, b -> {
        });
    }

    static JobCandidate job(Consumer<JobCandidate.Builder> f) {
        return job("J1", "C1", f);
    }

    static BigDecimal bd(long v) {
        return BigDecimal.valueOf(v);
    }

    static Scored score(MatchProfile p, JobCandidate j) {
        return MatchScorer.score(p, j, cfg2);
    }

    static FilterReason filter(MatchProfile p, JobCandidate j) {
        return MatchScorer.hardFilter(p, j, cfg2).orElse(null);
    }

    // ------------------------------------------------------------------

    @Test
    void 引擎参数解析正确_旧版本配置也能读() {
        assertThat(cfg.factorWeights().total()).as("v1 的旧字段名通过别名读进来").isEqualTo(100);
        assertThat(cfg.displayThreshold()).isEqualTo(80);
        assertThat(cfg.maxPerProject()).as("旧配置没有的字段用默认值").isEqualTo(2);
        assertThat(cfg.adjust()).isEqualTo(EngineConfig.Adjust.DEFAULT);

        EngineConfig.FactorWeights w = cfg2.factorWeights();
        assertThat(List.of(w.salary(), w.jobType(), w.commute(), w.conditions(), w.living(), w.arrival()))
                .containsExactly(30, 20, 15, 15, 10, 10);
        assertThat(cfg2.displayThreshold()).isEqualTo(60);
        assertThat(cfg2.resultCount()).isEqualTo(3);
        assertThat(cfg2.maxPerProject()).isEqualTo(2);
        assertThat(cfg2.maxPerCompanyPublic()).isEqualTo(2);
        assertThat(cfg2.levelHigh()).isEqualTo(85);
        assertThat(cfg2.levelMedium()).isEqualTo(70);
        assertThat(cfg2.adjust()).as("迁移里的微调分值 = 原文第二部分第 4 节").isEqualTo(EngineConfig.Adjust.DEFAULT);
    }

    @Test
    void 默认画像配默认岗位_六项满分() {
        Scored s = score(profile(), job("J1", "C1"));
        assertThat(s.factors()).isEqualTo(new MatchScorer.FactorScores(30, 20, 15, 15, 10, 10, 0));
        assertThat(s.matchScore()).isEqualByComparingTo("100");
        assertThat(s.level()).isEqualTo(Level.HIGH);
        assertThat(s.displayed()).isTrue();
        assertThat(filter(profile(), job("J1", "C1"))).isNull();
    }

    @Nested
    class 硬过滤 {

        @Test
        void 规则一_年龄不在岗位范围内_边界值放行() {
            JobCandidate j = job(b -> {
                b.ageMin = 20;
                b.ageMax = 40;
            });
            assertThat(filter(profile(b -> b.age = 41), j)).isEqualTo(FilterReason.AGE);
            assertThat(filter(profile(b -> b.age = 19), j)).isEqualTo(FilterReason.AGE);
            assertThat(filter(profile(b -> b.age = 40), j)).isNull();
            assertThat(filter(profile(b -> b.age = 20), j)).isNull();
            assertThat(filter(profile(b -> b.age = null), j)).as("没有年龄不做年龄过滤").isNull();
        }

        @Test
        void 规则二_岗位工种命中绝对不做() {
            MatchProfile p = profile(b -> b.jobReject = List.of(JobType.FOOD, JobType.LOGISTICS));
            assertThat(filter(p, job(b -> b.jobTags = List.of(JobType.ELECTRONICS, JobType.FOOD)))).isEqualTo(FilterReason.JOB_REJECT);
            assertThat(filter(p, job(b -> b.jobTags = List.of(JobType.ELECTRONICS)))).isNull();
            // 做过和不做重叠：以不做为准
            assertThat(filter(profile(b -> b.jobReject = List.of(JobType.ELECTRONICS)), job("J1", "C1"))).isEqualTo(FilterReason.JOB_REJECT);
        }

        @Test
        void 规则三_可到岗时间晚于岗位最晚到岗要求_还不确定按一周内() {
            JobCandidate urgent = job(b -> b.latestArrival = LatestArrival.ANYTIME);
            JobCandidate week = job(b -> b.latestArrival = LatestArrival.WITHIN_WEEK);
            JobCandidate month = job(b -> b.latestArrival = LatestArrival.WITHIN_MONTH);
            JobCandidate flexible = job(b -> b.latestArrival = LatestArrival.FLEXIBLE);
            MatchProfile anytime = profile(b -> b.availableTime = AvailableTime.ANYTIME);
            MatchProfile inWeek = profile(b -> b.availableTime = AvailableTime.WITHIN_WEEK);
            MatchProfile inMonth = profile(b -> b.availableTime = AvailableTime.WITHIN_MONTH);
            MatchProfile unsure = profile(b -> b.availableTime = AvailableTime.UNSURE);
            for (JobCandidate j : List.of(urgent, week, month, flexible)) {
                assertThat(filter(anytime, j)).isNull();
            }
            assertThat(filter(inWeek, urgent)).isEqualTo(FilterReason.ARRIVAL);
            assertThat(filter(inWeek, week)).isNull();
            assertThat(filter(inMonth, urgent)).as("一个月内：不推急招岗位").isEqualTo(FilterReason.ARRIVAL);
            assertThat(filter(inMonth, week)).isEqualTo(FilterReason.ARRIVAL);
            assertThat(filter(inMonth, month)).isNull();
            assertThat(filter(inMonth, flexible)).isNull();
            assertThat(filter(unsure, urgent)).as("还不确定按一周内，不按随时").isEqualTo(FilterReason.ARRIVAL);
            assertThat(filter(unsure, week)).isNull();
        }

        @Test
        void 规则四_夜班_站班_重体力与不接受冲突() {
            MatchProfile noNight = profile(b -> b.set(Condition.NIGHT, Accept.REJECT));
            assertThat(filter(noNight, job(b -> b.shift = ShiftType.NIGHT))).isEqualTo(FilterReason.CONDITION);
            assertThat(filter(noNight, job(b -> b.shift = ShiftType.TWO_SHIFT))).isEqualTo(FilterReason.CONDITION);
            assertThat(filter(noNight, job(b -> b.shift = ShiftType.LONG_DAY))).isNull();
            MatchProfile noStand = profile(b -> b.set(Condition.STAND, Accept.REJECT));
            assertThat(filter(noStand, job(b -> b.standType = StandType.STAND))).isEqualTo(FilterReason.CONDITION);
            assertThat(filter(noStand, job(b -> b.standType = StandType.MIXED))).isNull();
            MatchProfile noHeavy = profile(b -> b.set(Condition.PHYSICAL, Accept.REJECT));
            assertThat(filter(noHeavy, job(b -> b.physicalLevel = PhysicalLevel.HIGH))).isEqualTo(FilterReason.CONDITION);
            assertThat(filter(noHeavy, job(b -> b.physicalLevel = PhysicalLevel.MEDIUM))).isNull();
            // 看情况不做硬过滤
            assertThat(filter(profile(b -> b.set(Condition.NIGHT, Accept.DEPENDS)), job(b -> b.shift = ShiftType.NIGHT))).isNull();
            // 不接受白班 / 坐班 / 加班：不在硬过滤里，软打分该项 0 分
            assertThat(filter(profile(b -> b.set(Condition.DAY, Accept.REJECT)), job("J1", "C1"))).isNull();
            assertThat(filter(profile(b -> b.set(Condition.OVERTIME, Accept.REJECT)), job(b -> b.overtimeReq = OvertimeReq.HIGH))).isNull();
        }

        @Test
        void 规则五_打算住宿舍但岗位明确没有宿舍_住家且通勤明显超出() {
            MatchProfile dorm = profile();
            assertThat(filter(dorm, job(b -> b.dormType = DormType.NONE))).isEqualTo(FilterReason.DORM);
            assertThat(filter(dorm, job(b -> b.dormType = DormType.SUBSIDY))).as("不是明确没有住宿安排，不过滤").isNull();
            assertThat(filter(dorm, job(b -> b.dormType = DormType.UNKNOWN))).isNull();
            assertThat(filter(profile(b -> b.livingPlan = LivingPlan.RENT), job(b -> b.dormType = DormType.NONE))).isNull();
            assertThat(filter(profile(b -> b.livingPlan = LivingPlan.UNSURE), job(b -> b.dormType = DormType.NONE)))
                    .as("还没想好：不执行住宿硬过滤").isNull();

            // 住家 + 只接受 30 分钟内：同市不同区县估为 60 分钟内（略超，不过滤）；有定位且直线超过 25 公里（明显超出）才过滤
            MatchProfile home30 = profile(b -> {
                b.livingPlan = LivingPlan.HOME;
                b.commuteAccept = CommuteAccept.WITHIN_30MIN;
            });
            assertThat(filter(home30, job(b -> b.district = "太仓"))).isNull();
            MatchProfile home30Located = home30.toBuilder().build();
            MatchProfile.Builder lb = home30.toBuilder();
            lb.lng = new BigDecimal("120.958");
            lb.lat = new BigDecimal("31.385");
            home30Located = lb.build();
            JobCandidate far = job(b -> {
                b.lng = new BigDecimal("120.585");
                b.lat = new BigDecimal("31.299");
            });
            assertThat(MatchScorer.commute(home30Located, far).tier()).isEqualTo(MatchScorer.Tier.FAR);
            assertThat(filter(home30Located, far)).isEqualTo(FilterReason.COMMUTE);
            // 一致性用例五：30 分钟内 + 住宿舍 → 按较宽松的执行，不做通勤过滤
            MatchProfile.Builder db = home30Located.toBuilder();
            db.livingPlan = LivingPlan.DORM;
            assertThat(filter(db.build(), far)).isNull();
        }

        @Test
        void 规则六_名额与岗位状态() {
            assertThat(filter(profile(), job(b -> b.quotaRemaining = 0))).isEqualTo(FilterReason.QUOTA_FULL);
            assertThat(filter(profile(), job(b -> b.recruiting = false))).isEqualTo(FilterReason.NOT_RECRUITING);
        }

        @Test
        void 规则七_工资低于明确的底线超过两成才过滤_底线不确定不过滤() {
            // 底线 6001；中值 4800 → 低 20.01% 过滤；中值 4801 → 低 19.99% 不过滤
            MatchProfile p = profile(b -> {
                b.salaryFloorMin = 6001;
                b.salaryFloorMax = 8000;
            });
            assertThat(filter(p, job(b -> {
                b.salaryMin = bd(4600);
                b.salaryMax = bd(5000);
            }))).isEqualTo(FilterReason.SALARY);
            assertThat(filter(p, job(b -> {
                b.salaryMin = bd(4602);
                b.salaryMax = bd(5000);
            }))).isNull();
            // 岗位工资高于底线上限：不过滤也不额外加分
            assertThat(filter(p, job(b -> {
                b.salaryMin = bd(12000);
                b.salaryMax = bd(15000);
            }))).isNull();
            // 底线不确定、取上一份的档：差得再多也只是 0 分，不过滤
            MatchProfile derived = profile(b -> {
                b.salaryUnsure = true;
                b.salaryFloorMin = 8001;
                b.salaryFloorMax = 10000;
            });
            JobCandidate low = job(b -> {
                b.salaryMin = bd(4000);
                b.salaryMax = bd(4400);
            });
            assertThat(filter(derived, low)).isNull();
            assertThat(score(derived, low).factors().salary()).isZero();
        }

        @Test
        void 规则八_公司状态与诚信分() {
            assertThat(filter(profile(), job(b -> b.companyBlocked = true))).isEqualTo(FilterReason.COMPANY_BLOCKED);
            assertThat(filter(profile(), job(b -> b.companyCreditScore = 29))).isEqualTo(FilterReason.LOW_CREDIT);
            assertThat(filter(profile(), job(b -> b.companyCreditScore = 30))).isNull();
        }

        @Test
        void 规则九_核实投诉满三次或被停推() {
            assertThat(filter(profile(), job(b -> b.complaintVerified = 3))).isEqualTo(FilterReason.COMPLAINT);
            assertThat(filter(profile(), job(b -> b.complaintVerified = 2))).isNull();
            assertThat(filter(profile(), job(b -> b.jobWeight = BigDecimal.ZERO))).as("权重为 0（处罚停推）").isEqualTo(FilterReason.ZERO_WEIGHT);
            assertThat(filter(profile(), job(b -> b.jobWeight = new BigDecimal("0.200")))).as("权重只要大于 0 就不影响").isNull();
        }

        @Test
        void 标签缺失的岗位不进推荐池() {
            assertThat(filter(profile(), job(b -> b.tagsComplete = false))).isEqualTo(FilterReason.TAGS_INCOMPLETE);
            assertThat(filter(profile(), job(b -> b.standType = null))).isEqualTo(FilterReason.TAGS_INCOMPLETE);
            assertThat(filter(profile(), job(b -> b.jobTags = List.of()))).isEqualTo(FilterReason.TAGS_INCOMPLETE);
        }

        @Test
        void 外派_没选外派不推跨市_说不清和省内不推外省() {
            JobCandidate sameCity = job(b -> b.district = "吴中");
            JobCandidate otherCity = job(b -> {
                b.city = "无锡";
                b.district = "新吴";
            });
            JobCandidate otherProvince = job(b -> {
                b.province = "浙江";
                b.city = "嘉兴";
                b.district = "嘉善";
            });
            JobCandidate provinceUnknown = job(b -> {
                b.province = null;
                b.city = "南通";
                b.district = null;
            });
            MatchProfile none = profile();
            assertThat(filter(none, sameCity)).isNull();
            assertThat(filter(none, otherCity)).isEqualTo(FilterReason.RELOCATE);
            MatchProfile flexibleNoRelocate = profile(b -> b.commuteAccept = CommuteAccept.FLEXIBLE);
            assertThat(filter(flexibleNoRelocate, otherCity)).as("看情况但没选外派").isEqualTo(FilterReason.RELOCATE);
            MatchProfile city = profile(b -> {
                b.commuteAccept = CommuteAccept.FLEXIBLE;
                b.relocateAccept = RelocateAccept.SAME_CITY;
            });
            assertThat(filter(city, otherCity)).isEqualTo(FilterReason.RELOCATE);
            for (RelocateAccept r : List.of(RelocateAccept.SAME_PROVINCE, RelocateAccept.UNSURE)) {
                MatchProfile p = profile(b -> {
                    b.commuteAccept = CommuteAccept.FLEXIBLE;
                    b.relocateAccept = r;
                });
                assertThat(filter(p, otherCity)).as(r.name()).isNull();
                assertThat(filter(p, otherProvince)).as(r.name()).isEqualTo(FilterReason.RELOCATE);
                assertThat(filter(p, provinceUnknown)).as("省份不明按外省处理").isEqualTo(FilterReason.RELOCATE);
            }
            MatchProfile any = profile(b -> {
                b.commuteAccept = CommuteAccept.FLEXIBLE;
                b.relocateAccept = RelocateAccept.OTHER_PROVINCE;
            });
            assertThat(filter(any, otherProvince)).isNull();
            assertThat(filter(any, provinceUnknown)).isNull();
        }

        @Test
        void 被过滤的岗位不出现在结果里_并按原因计数() {
            MatchScorer.Outcome o = MatchScorer.match(profile(b -> b.jobReject = List.of(JobType.FOOD)), List.of(
                    job("J1", "C1"), job("J2", "C2", b -> b.quotaRemaining = 0), job("J3", "C3", b -> b.jobTags = List.of(JobType.FOOD)),
                    job("J4", "C4", b -> b.ageMax = 25), job("J5", "C5", b -> b.dormType = DormType.NONE)), cfg2, true);
            assertThat(o.results()).extracting(s -> s.job().jobId()).containsExactly("J1");
            assertThat(o.candidates()).isEqualTo(5);
            assertThat(o.filtered()).containsEntry(FilterReason.QUOTA_FULL, 1).containsEntry(FilterReason.JOB_REJECT, 1)
                    .containsEntry(FilterReason.AGE, 1).containsEntry(FilterReason.DORM, 1);
        }
    }

    @Nested
    class 通勤估算 {

        @Test
        void 没有定位时按行政区_同区县30分钟_同市60分钟_跨市超出() {
            MatchProfile p = profile();
            assertThat(MatchScorer.commute(p, job("J1", "C1")).tier()).isEqualTo(MatchScorer.Tier.T30);
            assertThat(MatchScorer.commute(p, job(b -> b.district = "吴中区")).tier()).isEqualTo(MatchScorer.Tier.T60);
            MatchScorer.Commute cross = MatchScorer.commute(p, job(b -> {
                b.city = "无锡市";
                b.district = "新吴区";
            }));
            assertThat(cross.tier()).isEqualTo(MatchScorer.Tier.FAR);
            assertThat(cross.crossCity()).isTrue();
            assertThat(cross.crossProvince()).as("省名带不带「省」都认").isFalse();
            // 县级市被填在「市」里（项目只填了城市）：与求职者的区县同名 → 同区县
            assertThat(MatchScorer.commute(p, job(b -> {
                b.province = null;
                b.city = "昆山市";
                b.district = null;
            })).tier()).isEqualTo(MatchScorer.Tier.T30);
            // 项目没填区县：同市 → 60 分钟内
            assertThat(MatchScorer.commute(p, job(b -> b.district = null)).tier()).isEqualTo(MatchScorer.Tier.T60);
            // 求职者没有区域信息（旧画像）：不知道
            MatchScorer.Commute unknown = MatchScorer.commute(profile(b -> b.currentArea = null), job("J1", "C1"));
            assertThat(unknown.tier()).isEqualTo(MatchScorer.Tier.UNKNOWN);
            assertThat(unknown.crossCity()).isFalse();
        }

        @Test
        void 双方都有定位时按直线距离_10公里和25公里分档() {
            MatchProfile p = profile(b -> {
                b.lng = new BigDecimal("120.958");
                b.lat = new BigDecimal("31.385");
            });
            // 约 4.5 公里 / 约 18 公里 / 约 37 公里
            assertThat(MatchScorer.commute(p, job(b -> {
                b.lng = new BigDecimal("120.958");
                b.lat = new BigDecimal("31.425");
            })).tier()).isEqualTo(MatchScorer.Tier.T30);
            assertThat(MatchScorer.commute(p, job(b -> {
                b.lng = new BigDecimal("120.958");
                b.lat = new BigDecimal("31.545");
            })).tier()).isEqualTo(MatchScorer.Tier.T60);
            MatchScorer.Commute far = MatchScorer.commute(p, job(b -> {
                b.lng = new BigDecimal("120.585");
                b.lat = new BigDecimal("31.299");
            }));
            assertThat(far.tier()).isEqualTo(MatchScorer.Tier.FAR);
            assertThat(far.crossCity()).as("同市但远，不算外派").isFalse();
            // 行政区上跨市但直线很近：不算外派
            MatchScorer.Commute near = MatchScorer.commute(p, job(b -> {
                b.city = "上海";
                b.province = "上海";
                b.district = "青浦";
                b.lng = new BigDecimal("121.000");
                b.lat = new BigDecimal("31.370");
            }));
            assertThat(near.tier()).isEqualTo(MatchScorer.Tier.T30);
            assertThat(near.crossCity()).isFalse();
        }
    }

    @Nested
    class 软打分 {

        @Test
        void 工资30分_达到底线满分_差距内线性递减_高出不加分_都不确定给15分() {
            MatchProfile p = profile(b -> {
                b.salaryFloorMin = 6001;
                b.salaryFloorMax = 8000;
            });
            assertThat(score(p, job(b -> {
                b.salaryMin = bd(6001);
                b.salaryMax = bd(6001);
            })).factors().salary()).isEqualTo(30);
            assertThat(score(p, job(b -> {
                b.salaryMin = bd(20000);
                b.salaryMax = bd(30000);
            })).factors().salary()).as("高于底线上限不额外加分").isEqualTo(30);
            // 中值 5401：低 10% → 约 15 分
            assertThat(score(p, job(b -> {
                b.salaryMin = bd(5001);
                b.salaryMax = bd(5801);
            })).factors().salary()).isEqualTo(15);
            // 中值 4801：低 19.99% → 0 分（未过滤）
            assertThat(score(p, job(b -> {
                b.salaryMin = bd(4602);
                b.salaryMax = bd(5000);
            })).factors().salary()).isZero();
            // 「4000 以下」的底线为 0：什么岗位都满分
            assertThat(score(profile(b -> {
                b.salaryFloorMin = 0;
                b.salaryFloorMax = 3999;
            }), job("J1", "C1")).factors().salary()).isEqualTo(30);
            // 默认策略四：两题都不确定 → 中间分 15
            MatchProfile unsure = profile(b -> {
                b.salaryUnsure = true;
                b.salaryFloorMin = null;
                b.salaryFloorMax = null;
                b.defaultFlags.add(Flags.SALARY);
            });
            assertThat(score(unsure, job("J1", "C1")).factors().salary()).isEqualTo(15);
            // 底线不确定但有上一份：按上一份的档正常比
            MatchProfile derived = profile(b -> b.salaryUnsure = true);
            assertThat(score(derived, job("J1", "C1")).factors().salary()).isEqualTo(30);
        }

        @Test
        void 工种20分_做过12分加热招8分_新手配新手友好满分() {
            // 只有这一个岗位时它的工种就是热招
            assertThat(score(profile(), job("J1", "C1")).factors().jobType()).isEqualTo(20);
            assertThat(score(profile(b -> b.jobHistory = List.of(JobType.FOOD)), job("J1", "C1")).factors().jobType()).as("没做过但热招").isEqualTo(8);
            // 候选池里有三个更热的工种：电子厂不算热招
            List<JobCandidate> pool = new ArrayList<>();
            pool.add(job("J1", "C1"));
            int n = 2;
            for (JobType t : List.of(JobType.FOOD, JobType.LOGISTICS, JobType.TEXTILE)) {
                for (int i = 0; i < 2; i++) {
                    pool.add(job("J" + n++, "C" + n, b -> b.jobTags = List.of(t)));
                }
            }
            assertThat(MatchScorer.hotTags(pool)).containsExactlyInAnyOrder(JobType.FOOD, JobType.LOGISTICS, JobType.TEXTILE);
            assertThat(MatchScorer.score(profile(), pool.get(0), cfg2, MatchScorer.hotTags(pool)).factors().jobType()).as("做过但不热招").isEqualTo(12);
            assertThat(MatchScorer.score(profile(b -> b.jobHistory = List.of(JobType.QC)), pool.get(0), cfg2, MatchScorer.hotTags(pool))
                    .factors().jobType()).as("没做过也不热招").isZero();

            // 默认策略一：新手
            MatchProfile newbie = profile(b -> {
                b.jobHistory = List.of();
                b.jobNewbie = true;
            });
            assertThat(score(newbie, job(b -> b.newbieFriendly = true)).factors().jobType()).isEqualTo(20);
            assertThat(score(newbie, job(b -> b.trainingProvided = true)).factors().jobType()).isEqualTo(20);
            assertThat(score(newbie, job("J1", "C1")).factors().jobType()).as("不是新手友好：中间分，不扣到底").isEqualTo(10);
            assertThat(score(newbie, job(b -> b.physicalLevel = PhysicalLevel.HIGH)).factors().jobType()).as("重体力且不是新手友好：不推荐").isZero();
            assertThat(score(newbie, job(b -> {
                b.physicalLevel = PhysicalLevel.HIGH;
                b.newbieFriendly = true;
            })).factors().jobType()).isEqualTo(20);
        }

        @Test
        void 通勤15分_各种接受度() {
            JobCandidate near = job("J1", "C1");
            JobCandidate mid = job(b -> b.district = "吴中");
            MatchProfile.Builder lb = profile().toBuilder();
            lb.lng = new BigDecimal("120.958");
            lb.lat = new BigDecimal("31.385");
            JobCandidate far = job(b -> {
                b.lng = new BigDecimal("120.585");
                b.lat = new BigDecimal("31.299");
            });
            JobCandidate farNoDorm = far.toBuilder().build();
            JobCandidate.Builder fb = far.toBuilder();
            fb.dormType = DormType.UNKNOWN;
            farNoDorm = fb.build();

            // 30 分钟内
            lb.commuteAccept = CommuteAccept.WITHIN_30MIN;
            assertThat(score(lb.build(), near).factors().commute()).isEqualTo(15);
            assertThat(score(lb.build(), mid).factors().commute()).as("略超").isEqualTo(7);
            assertThat(score(lb.build(), far).factors().commute()).as("明显超出").isZero();
            // 60 分钟内
            lb.commuteAccept = CommuteAccept.WITHIN_60MIN;
            assertThat(score(lb.build(), near).factors().commute()).isEqualTo(15);
            assertThat(score(lb.build(), mid).factors().commute()).isEqualTo(15);
            assertThat(score(lb.build(), far).factors().commute()).as("略超").isEqualTo(5);
            // 能住宿舍：岗位有宿舍 12 分；没有宿舍看远近
            lb.commuteAccept = CommuteAccept.DORM;
            assertThat(score(lb.build(), far).factors().commute()).isEqualTo(12);
            assertThat(score(lb.build(), near).factors().commute()).isEqualTo(12);
            lb.livingPlan = LivingPlan.RENT;
            assertThat(score(lb.build(), farNoDorm).factors().commute()).isZero();
            assertThat(score(lb.build(), mid.toBuilder().build()).factors().commute()).isEqualTo(12);
            JobCandidate.Builder mb = mid.toBuilder();
            mb.dormType = DormType.NONE;
            assertThat(score(lb.build(), mb.build()).factors().commute()).isEqualTo(8);
            // 默认策略五：看情况 → 不做通勤硬过滤，按距离和住宿条件综合给分
            lb.commuteAccept = CommuteAccept.FLEXIBLE;
            assertThat(filter(lb.build(), farNoDorm)).isNull();
            assertThat(score(lb.build(), near).factors().commute()).isEqualTo(12);
            assertThat(score(lb.build(), mid).factors().commute()).isEqualTo(10);
            assertThat(score(lb.build(), far).factors().commute()).as("远但有宿舍").isEqualTo(10);
            assertThat(score(lb.build(), farNoDorm).factors().commute()).isEqualTo(5);
            // 不知道求职者在哪（旧画像）：中性分
            assertThat(score(profile(b -> b.currentArea = null), near).factors().commute()).isEqualTo(10);
        }

        @Test
        void 班次体力15分_只看岗位实际要求的条件() {
            JobCandidate night = job(b -> {
                b.shift = ShiftType.TWO_SHIFT;
                b.standType = StandType.STAND;
                b.overtimeReq = OvertimeReq.DAILY_2H;
                b.physicalLevel = PhysicalLevel.HIGH;
            });
            assertThat(MatchScorer.required(night)).containsExactly(Condition.NIGHT, Condition.STAND, Condition.OVERTIME, Condition.PHYSICAL);
            assertThat(MatchScorer.required(job("J1", "C1"))).containsExactly(Condition.DAY);
            assertThat(MatchScorer.required(job(b -> {
                b.shift = ShiftType.LONG_DAY;
                b.standType = StandType.SIT;
            }))).as("长白班 = 白班 + 每天加班").containsExactly(Condition.DAY, Condition.SIT, Condition.OVERTIME);

            assertThat(score(profile(), night).factors().conditions()).isEqualTo(15);
            // 默认策略七：看情况 → 中间分 8
            assertThat(score(profile(b -> b.set(Condition.NIGHT, Accept.DEPENDS)), night).factors().conditions()).isEqualTo(8);
            assertThat(score(profile(b -> b.set(Condition.OVERTIME, Accept.DEPENDS).set(Condition.PHYSICAL, Accept.DEPENDS)), night)
                    .factors().conditions()).isEqualTo(8);
            // 不接受但没触发硬过滤（加班）：0 分
            assertThat(score(profile(b -> b.set(Condition.OVERTIME, Accept.REJECT)), night).factors().conditions()).isZero();
            assertThat(score(profile(b -> b.set(Condition.DAY, Accept.REJECT)), job("J1", "C1")).factors().conditions()).isZero();
            // 岗位不涉及的条件，选了不接受 / 看情况也不影响
            assertThat(score(profile(b -> b.set(Condition.NIGHT, Accept.REJECT).set(Condition.PHYSICAL, Accept.DEPENDS)
                    .set(Condition.SIT, Accept.REJECT)), job("J1", "C1")).factors().conditions()).isEqualTo(15);
        }

        @Test
        void 住宿10分_各种居住安排() {
            JobCandidate dorm = job("J1", "C1");
            JobCandidate paid = job(b -> b.dormType = DormType.PROVIDED_PAID);
            JobCandidate subsidy = job(b -> b.dormType = DormType.SUBSIDY);
            JobCandidate none = job(b -> b.dormType = DormType.NONE);
            JobCandidate unknown = job(b -> b.dormType = DormType.UNKNOWN);
            // 住宿舍
            assertThat(score(profile(), dorm).factors().living()).isEqualTo(10);
            assertThat(score(profile(), paid).factors().living()).isEqualTo(10);
            assertThat(score(profile(), subsidy).factors().living()).isZero();
            assertThat(score(profile(), unknown).factors().living()).isZero();
            // 住家每天通勤：通勤在范围内 8 分
            MatchProfile home = profile(b -> b.livingPlan = LivingPlan.HOME);
            assertThat(score(home, none).factors().living()).isEqualTo(8);
            MatchProfile home30 = profile(b -> {
                b.livingPlan = LivingPlan.HOME;
                b.commuteAccept = CommuteAccept.WITHIN_30MIN;
            });
            assertThat(score(home30, job(b -> b.district = "吴中")).factors().living()).as("通勤略超").isZero();
            // 自己租房：有住宿条件标签 6 分，否则 4 分
            MatchProfile rent = profile(b -> b.livingPlan = LivingPlan.RENT);
            assertThat(score(rent, dorm).factors().living()).isEqualTo(6);
            assertThat(score(rent, subsidy).factors().living()).isEqualTo(6);
            assertThat(score(rent, none).factors().living()).isEqualTo(4);
            // 默认策略八：还没想好 → 有宿舍 / 有住宿条件 6 分
            MatchProfile unsure = profile(b -> b.livingPlan = LivingPlan.UNSURE);
            assertThat(score(unsure, dorm).factors().living()).isEqualTo(6);
            assertThat(score(unsure, subsidy).factors().living()).isEqualTo(6);
            assertThat(score(unsure, none).factors().living()).isEqualTo(3);
        }

        @Test
        void 到岗10分() {
            JobCandidate urgent = job("J1", "C1");
            JobCandidate week = job(b -> b.latestArrival = LatestArrival.WITHIN_WEEK);
            JobCandidate flexible = job(b -> b.latestArrival = LatestArrival.FLEXIBLE);
            assertThat(score(profile(), urgent).factors().arrival()).as("随时 + 急招").isEqualTo(10);
            assertThat(score(profile(), week).factors().arrival()).isEqualTo(8);
            assertThat(score(profile(b -> b.availableTime = AvailableTime.WITHIN_WEEK), week).factors().arrival()).isEqualTo(8);
            assertThat(score(profile(b -> b.availableTime = AvailableTime.WITHIN_MONTH), flexible).factors().arrival()).isEqualTo(6);
            // 默认策略九：还不确定 → 按一周内，6 分
            assertThat(score(profile(b -> b.availableTime = AvailableTime.UNSURE), week).factors().arrival()).isEqualTo(6);
        }

        @Test
        void 满分按引擎参数缩放() throws Exception {
            ObjectNode n = JSON.valueToTree(cfg2);
            n.set("factorWeights", JSON.readTree("{\"salary\":40,\"jobType\":10,\"commute\":15,\"conditions\":15,\"living\":10,\"arrival\":10}"));
            EngineConfig c = JSON.treeToValue(n, EngineConfig.class);
            MatchProfile unsure = profile(b -> {
                b.salaryUnsure = true;
                b.salaryFloorMin = null;
            });
            Scored s = MatchScorer.score(unsure, job("J1", "C1"), c);
            assertThat(s.factors().salary()).as("中间分 15/30 × 40").isEqualTo(20);
            assertThat(s.factors().jobType()).as("20/20 × 10").isEqualTo(10);
            assertThat(s.matchScore()).isEqualByComparingTo("80");
        }
    }

    @Nested
    class 运营微调 {

        static final EngineConfig.Adjust A = EngineConfig.Adjust.DEFAULT;

        @Test
        void 各项加减分() {
            JobCandidate neutral = job(b -> {
                b.complaintVerified = 1;
                b.postedDays = 0;
            });
            assertThat(MatchScorer.adjust(neutral, A)).as("只有 1 次核实投诉").isEqualTo(-1);
            assertThat(MatchScorer.adjust(job(b -> {
                b.complaintVerified = 0;
                b.postedDays = 0;
            }), A)).as("零投诉").isEqualTo(1);
            assertThat(MatchScorer.adjust(job(b -> b.quotaRemaining = 3), A)).as("名额 ≤ 3：+2（另有投诉 −1、长挂 +1）").isEqualTo(2);
            assertThat(MatchScorer.adjust(job(b -> b.quotaRemaining = 4), A)).isZero();
            assertThat(MatchScorer.adjust(job(b -> b.postedDays = 30), A)).as("挂岗刚好 30 天不加").isEqualTo(-1);
            assertThat(MatchScorer.adjust(job(b -> b.postedDays = 31), A)).isZero();
            assertThat(MatchScorer.adjust(job(b -> b.companyCreditScore = 90), A)).as("诚信分 ≥ 90：+1").isEqualTo(1);
            assertThat(MatchScorer.adjust(job(b -> b.companyCreditScore = 59), A)).as("诚信分 < 60：−2").isEqualTo(-2);
            assertThat(MatchScorer.adjust(job(b -> b.companyCreditScore = 60), A)).isZero();
        }

        @Test
        void 总和夹在正负5之内_最终分不超过100不低于0() {
            // 原文默认分值下最多 +5：名额 +2、长挂 +1、诚信 +1、零投诉 +1
            JobCandidate best = job(b -> {
                b.quotaRemaining = 2;
                b.postedDays = 45;
                b.companyCreditScore = 95;
                b.complaintVerified = 0;
            });
            assertThat(MatchScorer.adjust(best, A)).isEqualTo(5);
            // 平台把单项调大后，总和仍然夹在 ±5
            EngineConfig.Adjust big = new EngineConfig.Adjust(5, 3, 5, 30, 5, 90, 5, 60, 5, 30, 5, 5, 3);
            assertThat(MatchScorer.adjust(best, big)).as("5 + 5 + 5 + 5 夹到 5").isEqualTo(5);
            JobCandidate worst = job(b -> {
                b.postedDays = 0;
                b.companyCreditScore = 40;
                b.complaintVerified = 2;
            });
            assertThat(MatchScorer.adjust(worst, big)).as("−5 − 5 夹到 −5").isEqualTo(-5);
            assertThat(MatchScorer.adjust(worst, A)).isEqualTo(-3);
            EngineConfig.Adjust small = new EngineConfig.Adjust(2, 3, 2, 30, 1, 90, 1, 60, 2, 30, 1, 1, 3);
            assertThat(MatchScorer.adjust(best, small)).as("上限调小到 2").isEqualTo(2);

            Scored top = score(profile(), best);
            assertThat(top.factors().adjust()).isEqualTo(5);
            assertThat(top.matchScore()).as("六项满分 100 + 5 仍是 100").isEqualByComparingTo("100");
            // 微调只是小幅加减：六项 85 分 + 5 = 90
            Scored s = score(profile(b -> {
                b.commuteAccept = CommuteAccept.WITHIN_30MIN;
                b.set(Condition.DAY, Accept.DEPENDS);
            }), best.toBuilder().build());
            JobCandidate.Builder mb = best.toBuilder();
            mb.district = "吴中";
            s = score(profile(b -> {
                b.commuteAccept = CommuteAccept.WITHIN_30MIN;
                b.set(Condition.DAY, Accept.DEPENDS);
            }), mb.build());
            assertThat(s.factors().base()).isEqualTo(85);
            assertThat(s.matchScore()).isEqualByComparingTo("90");
        }
    }

    @Nested
    class 排序与展示 {

        /** 六项 85 分的组合：30 分钟内但岗位在同市别的区（通勤 7）、白班选了看情况（条件 8）。 */
        static MatchProfile p85() {
            return profile(b -> {
                b.commuteAccept = CommuteAccept.WITHIN_30MIN;
                b.set(Condition.DAY, Accept.DEPENDS);
            });
        }

        static JobCandidate otherDistrict(Consumer<JobCandidate.Builder> f) {
            return job(b -> {
                b.district = "吴中";
                f.accept(b);
            });
        }

        @Test
        void 三档匹配度的边界_85和70() {
            Scored s85 = score(p85(), otherDistrict(b -> {
            }));
            assertThat(s85.matchScore()).isEqualByComparingTo("85");
            assertThat(s85.level()).isEqualTo(Level.HIGH);
            Scored s84 = score(p85(), otherDistrict(b -> b.postedDays = 0));
            assertThat(s84.matchScore()).isEqualByComparingTo("84");
            assertThat(s84.level()).isEqualTo(Level.MEDIUM);

            // 再把工资换成「都不确定」的中间分（−15）：70 / 69
            MatchProfile p70 = p85().toBuilder().build();
            MatchProfile.Builder b70 = p85().toBuilder();
            b70.salaryUnsure = true;
            b70.salaryFloorMin = null;
            b70.salaryFloorMax = null;
            p70 = b70.build();
            Scored s70 = score(p70, otherDistrict(b -> {
            }));
            assertThat(s70.matchScore()).isEqualByComparingTo("70");
            assertThat(s70.level()).isEqualTo(Level.MEDIUM);
            Scored s69 = score(p70, otherDistrict(b -> b.postedDays = 0));
            assertThat(s69.matchScore()).isEqualByComparingTo("69");
            assertThat(s69.level()).isEqualTo(Level.LOW);
            assertThat(s69.displayed()).as("一般也展示，只要过了展示线").isTrue();
        }

        @Test
        void 展示线60_低于的不展示但保留在结果里给经纪人参考() {
            MatchProfile.Builder b = p85().toBuilder();
            b.salaryUnsure = true;
            b.salaryFloorMin = null;
            b.salaryFloorMax = null;
            MatchProfile p = b.build();
            // 70 分的组合再去掉住宿 10 分（要住宿舍，岗位只有租房补助）
            Scored s60 = score(p, otherDistrict(x -> x.dormType = DormType.SUBSIDY));
            assertThat(s60.matchScore()).isEqualByComparingTo("60");
            assertThat(s60.displayed()).isTrue();
            assertThat(s60.level()).isEqualTo(Level.LOW);
            JobCandidate j59 = otherDistrict(x -> {
                x.dormType = DormType.SUBSIDY;
                x.postedDays = 0;
            });
            Scored s59 = score(p, j59);
            assertThat(s59.matchScore()).isEqualByComparingTo("59");
            assertThat(s59.displayed()).isFalse();

            MatchScorer.Outcome o = MatchScorer.match(p, List.of(j59), cfg2, false);
            assertThat(o.results()).hasSize(1);
            assertThat(o.anyDisplayed()).isFalse();
            assertThat(o.displayed()).isEmpty();
        }

        @Test
        void 同分先剩余名额少的_再诚信分高的_最后按岗位编号() {
            // 四个岗位微调后同为 100 分
            JobCandidate a = job("J-A", "C1", b -> b.quotaRemaining = 9);
            JobCandidate bJob = job("J-B", "C2", b -> b.quotaRemaining = 5);
            JobCandidate c = job("J-C", "C3", b -> {
                b.quotaRemaining = 5;
                b.companyCreditScore = 95;
            });
            JobCandidate d = job("J-D", "C4", b -> b.quotaRemaining = 9);
            EngineConfig four = withInts(cfg2, "resultCount", 4);
            MatchScorer.Outcome o = MatchScorer.match(profile(), List.of(a, bJob, c, d), four, true);
            assertThat(o.results()).extracting(s -> s.job().jobId()).containsExactly("J-C", "J-B", "J-A", "J-D");
            assertThat(o.results()).allMatch(s -> s.matchScore().intValue() == 100);
        }

        @Test
        void 分数高的排前面_只取前三个() {
            List<JobCandidate> jobs = List.of(
                    job("J1", "C1", b -> b.district = "吴中"),
                    job("J2", "C2"),
                    job("J3", "C3", b -> b.dormType = DormType.SUBSIDY),
                    job("J4", "C4", b -> b.latestArrival = LatestArrival.WITHIN_WEEK));
            MatchScorer.Outcome o = MatchScorer.match(profile(b -> b.commuteAccept = CommuteAccept.WITHIN_30MIN), jobs, cfg2, true);
            // J2 100；J4 到岗 8 → 98；J1 通勤 7 → 92；J3 住宿 0 → 90（第四，取不到）
            assertThat(o.results()).extracting(s -> s.job().jobId()).containsExactly("J2", "J4", "J1");
            assertThat(o.results()).extracting(s -> s.matchScore().intValue()).containsExactly(100, 98, 92);
        }

        @Test
        void 同公司同项目最多两个_公域和私域都生效() {
            List<JobCandidate> jobs = new ArrayList<>();
            for (int i = 1; i <= 3; i++) {
                jobs.add(job("J-A" + i, "C1"));
            }
            jobs.add(job("J-B1", "C1", b -> {
                b.projectId = "P-other";
                b.latestArrival = LatestArrival.WITHIN_WEEK;
            }));
            // 私域（只看本公司）：同项目三个 100 分的只留两个，第三个位置给另一个项目的 98 分岗位
            MatchScorer.Outcome priv = MatchScorer.match(profile(), jobs, cfg2, false);
            assertThat(priv.results()).extracting(s -> s.job().jobId()).containsExactly("J-A1", "J-A2", "J-B1");
            // 公域：同公司最多 2 个（maxPerCompanyPublic），另一个项目的也进不来；换一家公司的可以
            MatchScorer.Outcome pub = MatchScorer.match(profile(), jobs, cfg2, true);
            assertThat(pub.results()).extracting(s -> s.job().jobId()).containsExactly("J-A1", "J-A2");
            jobs.add(job("J-C1", "C2", b -> b.dormType = DormType.SUBSIDY));
            assertThat(MatchScorer.match(profile(), jobs, cfg2, true).results()).extracting(s -> s.job().jobId())
                    .containsExactly("J-A1", "J-A2", "J-C1");
            // 上限可调
            assertThat(MatchScorer.match(profile(), jobs, withInts(cfg2, "maxPerProject", 1), false).results())
                    .extracting(s -> s.job().jobId()).containsExactly("J-A1", "J-B1", "J-C1");
        }

        @Test
        void 岗位权重不再参与排序_同样输入结果确定() {
            JobCandidate heavy = job("J1", "C1", b -> b.jobWeight = new BigDecimal("0.200"));
            JobCandidate light = job("J2", "C2", b -> b.district = "吴中");
            MatchProfile p = profile(b -> b.commuteAccept = CommuteAccept.WITHIN_30MIN);
            MatchScorer.Outcome o1 = MatchScorer.match(p, List.of(light, heavy), cfg2, true);
            MatchScorer.Outcome o2 = MatchScorer.match(p, List.of(heavy, light), cfg2, true);
            assertThat(o1.results()).extracting(s -> s.job().jobId()).as("权重 0.2 的岗位分数高照样排第一").containsExactly("J1", "J2");
            assertThat(o1.results()).isEqualTo(o2.results());
            assertThat(o1.results().get(0).sortScore()).isEqualByComparingTo(o1.results().get(0).matchScore());
        }
    }

    @Nested
    class 理由与提示 {

        @Test
        void 每个结果都有推荐理由和至少一句风险提示_不出现禁用词和金额() {
            List<MatchProfile> profiles = List.of(
                    profile(),
                    profile(b -> {
                        b.jobHistory = List.of();
                        b.jobNewbie = true;
                        b.defaultFlags.add(Flags.NEWBIE);
                    }),
                    profile(b -> {
                        b.salaryUnsure = true;
                        b.salaryFloorMin = null;
                        b.salaryFloorMax = null;
                        b.defaultFlags.add(Flags.SALARY);
                    }),
                    profile(b -> {
                        b.salaryUnsure = true;
                        b.defaultFlags.add(Flags.SALARY);
                    }),
                    profile(b -> {
                        b.commuteAccept = CommuteAccept.FLEXIBLE;
                        b.relocateAccept = RelocateAccept.UNSURE;
                        b.defaultFlags.addAll(List.of(Flags.COMMUTE, Flags.RELOCATE));
                    }),
                    profile(b -> {
                        b.set(Condition.NIGHT, Accept.DEPENDS).set(Condition.OVERTIME, Accept.REJECT).set(Condition.DAY, Accept.DEPENDS);
                        b.defaultFlags.add(Flags.CONDITION);
                    }),
                    profile(b -> {
                        b.livingPlan = LivingPlan.UNSURE;
                        b.availableTime = AvailableTime.UNSURE;
                        b.defaultFlags.addAll(List.of(Flags.LIVING, Flags.ARRIVAL));
                    }),
                    profile(b -> {
                        b.livingPlan = LivingPlan.HOME;
                        b.commuteAccept = CommuteAccept.WITHIN_30MIN;
                        b.age = 44;
                        b.salaryFloorMin = 6001;
                        b.salaryFloorMax = 8000;
                    }),
                    MatchProfile.fromLegacy(new LegacyProfile(LegacyProfile.FactoryWillingness.YES, null, null, null, null, null,
                            null, 0, null, null, null)),
                    MatchProfile.blank());
            List<JobCandidate> jobs = List.of(
                    job("J1", "C1"),
                    job("J2", "C2", b -> {
                        b.shift = ShiftType.TWO_SHIFT;
                        b.overtimeReq = OvertimeReq.DAILY_2H;
                        b.nightAllowance = true;
                        b.latestArrival = LatestArrival.FLEXIBLE;
                    }),
                    job("J3", "C3", b -> {
                        b.dormType = DormType.UNKNOWN;
                        b.district = "吴中";
                        b.newbieFriendly = true;
                        b.trainingProvided = true;
                        b.latestArrival = LatestArrival.WITHIN_WEEK;
                        b.ageMax = 45;
                    }),
                    job("J4", "C4", b -> {
                        b.city = "无锡";
                        b.district = "新吴";
                        b.dormType = DormType.SUBSIDY;
                        b.latestArrival = LatestArrival.WITHIN_MONTH;
                    }));
            int checked = 0;
            for (MatchProfile p : profiles) {
                for (JobCandidate j : jobs) {
                    if (MatchScorer.hardFilter(p, j, cfg2).isPresent()) {
                        continue;
                    }
                    Scored s = score(p, j);
                    checked++;
                    assertThat(s.reason()).as(j.jobId()).isNotBlank().endsWith("。").hasSizeLessThanOrEqualTo(500);
                    assertThat(s.risks()).as(j.jobId()).isNotEmpty().hasSizeLessThanOrEqualTo(4).allMatch(r -> !r.isBlank());
                    List<String> all = new ArrayList<>(s.risks());
                    all.add(s.reason());
                    all.addAll(s.defaultNotes());
                    all.addAll(ReasonText.defaultNotes(p));
                    all.add(ReasonText.NO_NEWBIE_JOB);
                    for (String text : all) {
                        for (String banned : ReasonText.BANNED) {
                            assertThat(text).doesNotContain(banned);
                        }
                        assertThat(text).as("不写具体金额").doesNotContainPattern("\\d{3,}").doesNotContain("补贴").doesNotContain("元");
                    }
                }
            }
            assertThat(checked).isGreaterThan(25);
        }

        @Test
        void 标准推荐_模板一() {
            Scored s = score(profile(), job("J1", "C1"));
            assertThat(s.reason()).isEqualTo("该岗位与你做过的工作相关，综合到手工资不低于你的最低要求，通勤在你接受范围内，班次和体力条件匹配，该岗位提供宿舍，到岗时间匹配。");
            assertThat(s.risks()).containsExactly("宿舍是否提供、是否收费以岗位详情和驻场确认为准。");
            assertThat(s.defaultNotes()).containsExactly("这些工作条件你都能接受，已优先按工资、路程、工种给你找。");
            // 没有任何特别情况时也有一句兜底提示
            Scored plain = score(profile(b -> {
                b.livingPlan = LivingPlan.RENT;
                b.set(Condition.SIT, Accept.REJECT);
            }), job("J1", "C1"));
            assertThat(plain.risks()).containsExactly(ReasonText.FALLBACK_RISK);
            assertThat(plain.defaultNotes()).isEmpty();
        }

        @Test
        void 新手_工资默认_住宿默认_到岗默认_模板二三五六() {
            MatchProfile p = profile(b -> {
                b.jobHistory = List.of();
                b.jobNewbie = true;
                b.salaryUnsure = true;
                b.salaryFloorMin = null;
                b.salaryFloorMax = null;
                b.livingPlan = LivingPlan.UNSURE;
                b.availableTime = AvailableTime.UNSURE;
                b.defaultFlags.addAll(List.of(Flags.NEWBIE, Flags.SALARY, Flags.LIVING, Flags.ARRIVAL));
            });
            Scored s = score(p, job(b -> {
                b.newbieFriendly = true;
                b.trainingProvided = true;
                b.latestArrival = LatestArrival.WITHIN_WEEK;
            }));
            assertThat(s.reason()).contains("你表示没做过这类工作，该岗位标注新手友好并提供培训")
                    .contains("你未确定最低到手工资，系统按平台同类岗位的工资区间推荐")
                    .contains("你还没想好住哪儿，该岗位有住宿条件")
                    .contains("你到岗时间还不确定，系统先按一周内可到岗推荐");
            assertThat(s.risks()).contains("实际到手工资以岗位详情和驻场确认为准。", "宿舍是否提供、是否收费以岗位详情和驻场确认为准。",
                    "如实际到岗时间晚于一周，需与驻场确认岗位是否可等。", "建议报名前确认培训安排和实际工作内容。");
            assertThat(s.defaultNotes()).contains("先按新手友好岗位推荐，后续可根据报名反馈调整。",
                    "按平台同类岗位默认工资区间推荐；重新答题可以填写最低要求。", "先按有住宿条件的岗位推荐。",
                    "先按一周内可到岗推荐；重新答题可以修改到岗时间。");
            assertThat(s.factors().salary()).isEqualTo(15);
            assertThat(s.factors().living()).isEqualTo(6);
            assertThat(s.factors().arrival()).isEqualTo(6);
        }

        @Test
        void 看情况的条件写明是哪一项_夜班另有计薪项时说明以详情为准_模板七() {
            MatchProfile p = profile(b -> {
                b.set(Condition.NIGHT, Accept.DEPENDS).set(Condition.OVERTIME, Accept.DEPENDS).set(Condition.PHYSICAL, Accept.DEPENDS);
                b.defaultFlags.add(Flags.CONDITION);
            });
            Scored s = score(p, job(b -> {
                b.shift = ShiftType.NIGHT;
                b.overtimeReq = OvertimeReq.WEEKEND;
                b.nightAllowance = true;
            }));
            assertThat(s.risks().get(0)).isEqualTo("该岗位的「夜班 / 两班倒」「加班」你选择了看情况，系统按可协商处理，"
                    + "建议报名前与驻场确认该条件是否满足，避免到岗后落差。该岗位夜班另有计薪项，具体以岗位详情为准。");
            assertThat(s.reason()).doesNotContain("班次和体力条件匹配");
            assertThat(s.defaultNotes()).contains("有的工作条件你选择了看情况，建议报名前与驻场确认。");
            // 这个岗位不涉及看情况的那几项：不带这条说明，理由里照常写条件匹配
            Scored day = score(p, job("J1", "C1"));
            assertThat(day.reason()).contains("班次和体力条件匹配");
            assertThat(day.defaultNotes()).doesNotContain("有的工作条件你选择了看情况，建议报名前与驻场确认。");
            // 不接受但没被过滤的条件也要提醒
            Scored ot = score(profile(b -> b.set(Condition.OVERTIME, Accept.REJECT)), job(b -> b.overtimeReq = OvertimeReq.HIGH));
            assertThat(ot.risks().get(0)).isEqualTo("该岗位需要「加班」，这一项你选了不接受，报名前请先确认能否适应。");
        }

        @Test
        void 通勤看情况与外派_模板四和八_范围说不清只推省内() {
            MatchProfile flexible = profile(b -> {
                b.commuteAccept = CommuteAccept.FLEXIBLE;
                b.defaultFlags.add(Flags.COMMUTE);
            });
            Scored s = score(flexible, job(b -> b.district = "吴中"));
            assertThat(s.reason()).contains("你对通勤选择了看情况，系统先按通勤可协商的岗位推荐");
            assertThat(s.risks()).contains("报名前需与驻场确认实际通勤时间和住宿安排。");
            assertThat(s.defaultNotes()).contains("先按通勤可协商的岗位推荐。");

            MatchProfile relocate = profile(b -> {
                b.commuteAccept = CommuteAccept.FLEXIBLE;
                b.relocateAccept = RelocateAccept.UNSURE;
                b.defaultFlags.addAll(List.of(Flags.COMMUTE, Flags.RELOCATE));
            });
            JobCandidate wuxi = job("J2", "C2", b -> {
                b.city = "无锡";
                b.district = "新吴";
            });
            JobCandidate jiaxing = job("J3", "C3", b -> {
                b.province = "浙江";
                b.city = "嘉兴";
                b.district = "嘉善";
            });
            MatchScorer.Outcome o = MatchScorer.match(relocate, List.of(wuxi, jiaxing), cfg2, true);
            assertThat(o.results()).extracting(x -> x.job().jobId()).as("默认策略六：只推同市和省内").containsExactly("J2");
            Scored w = o.results().get(0);
            assertThat(w.reason()).contains("你表示可以外派，该岗位的工作地点在你选择的外派范围内");
            assertThat(w.risks()).contains("外派岗位需确认住宿、往返频率和实际工作地点。");
            assertThat(w.defaultNotes()).contains("外派范围未明确，先按同市和省内推荐。");
            assertThat(w.factors().commute()).as("看情况 + 跨市 + 有宿舍").isEqualTo(10);
            assertThat(o.defaultNotes()).contains("先按通勤可协商的岗位推荐。", "外派范围未明确，先按同市和省内推荐。");
        }

        @Test
        void 年龄贴近岗位上限和工资略低于底线都有提示() {
            JobCandidate j = job(b -> {
                b.ageMax = 45;
                b.salaryMin = bd(4700);
                b.salaryMax = bd(5100);
            });
            Scored near = score(profile(b -> b.age = 43), j);
            assertThat(near.risks()).contains("该岗位年龄要求较紧，建议尽快确认。", "该岗位综合到手工资略低于你的最低要求，实际到手以岗位详情和驻场确认为准。");
            assertThat(near.reason()).doesNotContain("不低于你的最低要求");
            assertThat(score(profile(b -> b.age = 45), j).risks()).as("等于上限：放行并提示").contains("该岗位年龄要求较紧，建议尽快确认。");
            assertThat(score(profile(b -> b.age = 18), j).risks()).as("等于下限也提示").contains("该岗位年龄要求较紧，建议尽快确认。");
            assertThat(score(profile(b -> b.age = 42), j).risks()).doesNotContain("该岗位年龄要求较紧，建议尽快确认。");
            // 住宿舍但岗位只有租房补助 / 待确认：说事实，不说「你没补贴」
            assertThat(score(profile(), job(b -> b.dormType = DormType.SUBSIDY)).risks()).contains("该岗位未提供宿舍，报名前请先确认住宿怎么安排。");
            assertThat(score(profile(), job(b -> b.dormType = DormType.UNKNOWN)).risks()).contains("该岗位住宿情况待确认，报名前请先问清楚。");
        }

        @Test
        void 新手但没有新手友好岗位_整次匹配给出说明() {
            MatchProfile newbie = profile(b -> {
                b.jobHistory = List.of();
                b.jobNewbie = true;
                b.defaultFlags.add(Flags.NEWBIE);
            });
            MatchScorer.Outcome none = MatchScorer.match(newbie, List.of(job("J1", "C1")), cfg2, true);
            assertThat(none.defaultNotes()).contains("先按新手友好岗位推荐，后续可根据报名反馈调整。", ReasonText.NO_NEWBIE_JOB);
            MatchScorer.Outcome empty = MatchScorer.match(newbie, List.of(), cfg2, true);
            assertThat(empty.results()).isEmpty();
            assertThat(empty.defaultNotes()).contains(ReasonText.NO_NEWBIE_JOB);
            MatchScorer.Outcome has = MatchScorer.match(newbie, List.of(job("J1", "C1"), job("J2", "C2", b -> b.newbieFriendly = true)), cfg2, true);
            assertThat(has.defaultNotes()).doesNotContain(ReasonText.NO_NEWBIE_JOB);
            assertThat(has.results().get(0).job().jobId()).as("新手友好岗位排前面").isEqualTo("J2");
        }
    }

    @Nested
    class 旧版画像 {

        @Test
        void 旧会话的画像可以读出来并参与新打分_旧的进厂与地域硬过滤保留() {
            String v2 = "{\"factory\":\"NO\",\"lockedCity\":\"苏州市\",\"jobType\":\"ELECTRONICS\",\"salaryMin\":null,\"salaryMax\":null,"
                    + "\"shift\":null,\"dorm\":\"REQUIRED\",\"workYears\":2,\"age\":30,\"lng\":null,\"lat\":null,"
                    + "\"shiftTolerance\":{\"DAY\":\"ACCEPT\",\"NIGHT\":\"REJECT\",\"TWO_SHIFT\":\"DEPENDS\",\"LONG_DAY\":\"ACCEPT\"},\"shiftNotes\":null}";
            MatchProfile p = MatchProfile.read(new ObjectMapper(), v2);
            assertThat(filter(p, job("J1", "C1"))).as("不接受进厂").isEqualTo(FilterReason.FACTORY);
            assertThat(filter(p, job(b -> b.factoryJob = false))).isNull();
            assertThat(filter(p, job(b -> {
                b.factoryJob = false;
                b.city = "无锡";
            }))).as("只看苏州").isEqualTo(FilterReason.REGION);
            assertThat(filter(p, job(b -> {
                b.factoryJob = false;
                b.shift = ShiftType.TWO_SHIFT;
            }))).as("夜班 / 两班倒取较严的：不接受").isEqualTo(FilterReason.CONDITION);
            Scored s = score(p, job(b -> b.factoryJob = false));
            // 工资没问 15、期望工种当作做过 20、同市 60 分钟内（看情况）10、白班接受 15、要住宿 10、按一周内 8
            assertThat(s.factors()).isEqualTo(new MatchScorer.FactorScores(15, 20, 10, 15, 10, 8, 0));
            assertThat(s.reason()).isNotBlank();
            assertThat(s.risks()).isNotEmpty();
            assertThat(s.defaultNotes()).isEmpty();

            // 放宽后（经纪人报告找备选）：进厂、地域、夜班都不再拦
            MatchProfile loose = p.loosened();
            assertThat(filter(loose, job(b -> {
                b.city = "无锡";
                b.shift = ShiftType.NIGHT;
                b.dormType = DormType.NONE;
            }))).isNull();
        }

        @Test
        void v3画像放宽后去掉工种排除_地点住宿不设限_不接受改为看情况() {
            MatchProfile p = profile(b -> {
                b.jobReject = List.of(JobType.ELECTRONICS);
                b.set(Condition.NIGHT, Accept.REJECT);
            });
            JobCandidate j = job(b -> {
                b.province = "浙江";
                b.city = "嘉兴";
                b.shift = ShiftType.NIGHT;
                b.dormType = DormType.NONE;
            });
            assertThat(filter(p, j)).isNotNull();
            assertThat(filter(p.loosened(), j)).isNull();
            assertThat(filter(p.loosened(), job(b -> b.ageMax = 25))).as("年龄不放宽").isEqualTo(FilterReason.AGE);
            assertThat(filter(MatchProfile.blank(), j)).as("没有匹配记录时的空白画像什么都不限").isNull();
        }
    }

    static EngineConfig withInts(EngineConfig base, String key, int value) {
        try {
            ObjectNode n = JSON.valueToTree(base);
            n.put(key, value);
            return JSON.treeToValue(n, EngineConfig.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ 反选回写（D-73）

    @Nested
    class 不合适反馈参与排序 {

        private int adjustOf(JobCandidate j, MatchScorer.Feedback fb) {
            MatchScorer.Outcome o = MatchScorer.match(profile(), List.of(j), cfg2, false, fb);
            assertThat(o.results()).hasSize(1);
            return o.results().get(0).factors().adjust();
        }

        @Test
        void 没有反馈时和原来一样() {
            JobCandidate j = job("J1", "C1");
            assertThat(MatchScorer.match(profile(), List.of(j), cfg2, false, MatchScorer.Feedback.NONE).results())
                    .isEqualTo(MatchScorer.match(profile(), List.of(j), cfg2, false).results());
            assertThat(adjustOf(j, MatchScorer.Feedback.NONE)).isZero();
        }

        @Test
        void 同工种说过不想干_一次减2_两次减5_三次不再推荐_别的工种不受影响() {
            JobCandidate j = job("J1", "C1");
            assertThat(adjustOf(j, new MatchScorer.Feedback(java.util.Map.of(JobType.ELECTRONICS, 1), false, false))).isEqualTo(-2);
            assertThat(adjustOf(j, new MatchScorer.Feedback(java.util.Map.of(JobType.ELECTRONICS, 2), false, false))).isEqualTo(-5);
            MatchScorer.Feedback three = new MatchScorer.Feedback(java.util.Map.of(JobType.ELECTRONICS, 3), false, false);
            MatchScorer.Outcome o = MatchScorer.match(profile(), List.of(j), cfg2, false, three);
            assertThat(o.results()).as("累计 3 次：不进推荐").isEmpty();
            assertThat(o.filtered()).as("不算硬过滤，不进被过滤原因统计").isEmpty();
            assertThat(adjustOf(j, new MatchScorer.Feedback(java.util.Map.of(JobType.FOOD, 3), false, false))).isZero();
        }

        @Test
        void 说过太远_三十分钟以外的岗位减2分_近的不减() {
            MatchScorer.Feedback far = new MatchScorer.Feedback(java.util.Map.of(), true, false);
            assertThat(adjustOf(job("J1", "C1"), far)).as("同区县估 30 分钟内").isZero();
            assertThat(adjustOf(job(b -> b.district = "吴中"), far)).as("同市不同区县估 60 分钟内").isEqualTo(-2);
        }

        @Test
        void 说过工资低_按底线上调一档看_够不着的减2分_不超过他选的档位上限() {
            MatchScorer.Feedback low = new MatchScorer.Feedback(java.util.Map.of(), false, true);
            // 默认画像底线 5001、档位上限 6000 → 按 6000 看；默认岗位到手中值 6150 够得着
            assertThat(adjustOf(job("J1", "C1"), low)).isZero();
            JobCandidate cheaper = job(b -> {
                b.salaryMin = bd(5200);
                b.salaryMax = bd(6000);
            });
            assertThat(score(profile(), cheaper).factors().salary()).as("没反馈时这个岗位工资项满分（中值 5600 ≥ 底线 5001）").isEqualTo(30);
            assertThat(adjustOf(cheaper, low)).isEqualTo(-2);
        }

        @Test
        void 几项反馈叠加_合计不超过运营微调上限() {
            MatchScorer.Feedback all = new MatchScorer.Feedback(java.util.Map.of(JobType.ELECTRONICS, 2), true, true);
            JobCandidate j = job(b -> {
                b.district = "吴中";
                b.salaryMin = bd(5200);
                b.salaryMax = bd(6000);
            });
            assertThat(adjustOf(j, all)).isEqualTo(-5);
        }
    }

    // ------------------------------------------------------------------ 一致性校验（D-74）

    @Nested
    class 一致性校验 {

        @Test
        void 默认画像不触发() {
            assertThat(Consistency.checks(profile())).isEmpty();
            assertThat(Consistency.notes(profile())).isEmpty();
        }

        @Test
        void 底线比上一份高两档及以上才提示_高一档不提示_底线不确定不提示() {
            // 上一份 5000—6000（第 3 档）
            assertThat(Consistency.checks(profile(b -> b.salaryFloorMin = 6001))).as("6000—8000，高一档").isEmpty();
            assertThat(Consistency.checks(profile(b -> b.salaryFloorMin = 8001))).as("8000—10000，高两档")
                    .containsExactly(Consistency.SALARY_GAP_LARGE);
            assertThat(Consistency.checks(profile(b -> b.salaryFloorMin = 4000))).as("比上一份低").isEmpty();
            assertThat(Consistency.checks(profile(b -> {
                b.salaryFloorMin = 8001;
                b.salaryUnsure = true;
            }))).isEmpty();
            assertThat(Consistency.checks(profile(b -> {
                b.salaryFloorMin = 8001;
                b.lastSalaryRange = "UNKNOWN";
            }))).as("上一份说不清，没法比").isEmpty();
        }

        @Test
        void 三十分钟内通勤又住宿舍_提示并写进结果说明() {
            MatchProfile p = profile(b -> b.commuteAccept = CommuteAccept.WITHIN_30MIN);
            assertThat(Consistency.checks(p)).containsExactly(Consistency.COMMUTE_LIVING_CONFLICT);
            assertThat(ReasonText.defaultNotes(p)).anyMatch(n -> n.contains("已按住宿舍给你找"));
            assertThat(Consistency.checks(profile(b -> {
                b.commuteAccept = CommuteAccept.WITHIN_30MIN;
                b.livingPlan = LivingPlan.HOME;
            }))).isEmpty();
        }
    }
}
