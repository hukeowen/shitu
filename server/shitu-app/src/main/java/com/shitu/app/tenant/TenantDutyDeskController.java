package com.shitu.app.tenant;

import com.shitu.common.api.ApiResponse;
import com.shitu.framework.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 每周在岗确认（D-67）、日结发放登记（D-68）。 */
@Tag(name = "驻场端 · 每周在岗确认、日结发放登记")
@RestController
@RequestMapping("/api/v1/tenant")
@PreAuthorize("hasAnyRole('SITE','PM')")
public class TenantDutyDeskController {

    public record WeekConfirmRequest(@NotNull(message = "请选择要确认的周") LocalDate weekStart) {
    }

    public record PayItemRequest(@NotBlank String employmentId, @NotNull(message = "请填写金额") BigDecimal amount) {
    }

    public record PayBatchRequest(@NotNull(message = "请选择日期") LocalDate date,
                                  @NotEmpty(message = "请选择要发放的人") List<@Valid PayItemRequest> items,
                                  @Size(max = 100, message = "备注不超过 100 字") String remark) {
    }

    public record VoidRequest(@NotBlank(message = "请写明撤销原因") @Size(max = 100, message = "原因不超过 100 字") String reason) {
    }

    private final DutyDeskService desk;

    public TenantDutyDeskController(DutyDeskService desk) {
        this.desk = desk;
    }

    @Operation(summary = "上周和本周的在岗情况与确认状态")
    @GetMapping("/duty/weeks")
    public ApiResponse<List<DutyDeskService.Week>> weeks() {
        return ApiResponse.ok(desk.weeks(CurrentUser.get()));
    }

    @Operation(summary = "一键确认这一周全部在岗（已标请假 / 旷工的除外）")
    @PostMapping("/duty/weeks/confirm")
    public ApiResponse<DutyDeskService.WeekConfirmResult> confirmWeek(@Valid @RequestBody WeekConfirmRequest req) {
        return ApiResponse.ok(desk.confirmWeek(CurrentUser.get(), req.weekStart()));
    }

    @Operation(summary = "日结发放名单：这一天在职的人、当天状态、异常提醒、是否已登记")
    @GetMapping("/daily-pay/roster")
    public ApiResponse<DutyDeskService.PayRoster> payRoster(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.ok(desk.payRoster(CurrentUser.get(), date));
    }

    @Operation(summary = "日结台账：一段时间内的全部登记（含已撤销），最长 92 天；不传时间 = 本月")
    @GetMapping("/daily-pay/records")
    public ApiResponse<List<DutyDeskService.PayRecord>> payRecords(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(desk.payRecords(CurrentUser.get(), from, to));
    }

    @Operation(summary = "批量登记日结发放（多人各自金额；登记不上的在 skipped 里说明原因）")
    @PostMapping("/daily-pay/batch")
    public ApiResponse<DutyDeskService.PayBatchResult> payBatch(@Valid @RequestBody PayBatchRequest req) {
        return ApiResponse.ok(desk.payBatch(CurrentUser.get(), req.date(),
                req.items().stream().map(i -> new DutyDeskService.PayItem(i.employmentId(), i.amount())).toList(), req.remark()));
    }

    @Operation(summary = "撤销一笔日结登记（登记后 24 小时内）")
    @PostMapping("/daily-pay/{payId}/void")
    public ApiResponse<Void> voidPay(@PathVariable String payId, @Valid @RequestBody VoidRequest req) {
        desk.voidPay(CurrentUser.get(), payId, req.reason());
        return ApiResponse.ok(null);
    }
}
