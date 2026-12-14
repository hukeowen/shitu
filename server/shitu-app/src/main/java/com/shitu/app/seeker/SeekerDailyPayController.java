package com.shitu.app.seeker;

import com.shitu.app.tenant.DutyDeskService;
import com.shitu.common.api.ApiResponse;
import com.shitu.framework.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 求职者查看驻场给自己登记的日结工钱（D-68）。 */
@Tag(name = "求职者端 · 日结记录")
@RestController
@RequestMapping("/api/v1/seeker")
public class SeekerDailyPayController {

    private final DutyDeskService desk;

    public SeekerDailyPayController(DutyDeskService desk) {
        this.desk = desk;
    }

    @Operation(summary = "我的日结记录（近 90 天）")
    @GetMapping("/daily-pays")
    public ApiResponse<List<DutyDeskService.MyPay>> dailyPays() {
        return ApiResponse.ok(desk.mine(CurrentUser.subjectId()));
    }
}
