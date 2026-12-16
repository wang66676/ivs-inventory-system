package com.ivs.app.finance;

import com.ivs.shared.security.CurrentActorProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** 金融分期对接管理接口：申请、事件、轮询、异常任务与对接状态。 */
@RestController
@RequestMapping("/api/ivs/finance")
public class FinanceIntegrationController {
    private final FinanceIntegrationService service;
    private final CurrentActorProvider actors;

    public FinanceIntegrationController(FinanceIntegrationService service, CurrentActorProvider actors) {
        this.service = service;
        this.actors = actors;
    }

    @GetMapping("/status")
    @PreAuthorize("hasAnyAuthority('IVS_READ','IVS_FINANCE_READ')")
    public FinanceApi.FinanceIntegrationStatusView status() {
        return service.status();
    }

    @GetMapping("/applications")
    @PreAuthorize("hasAnyAuthority('IVS_READ','IVS_FINANCE_READ')")
    public List<FinanceApi.FinanceApplicationView> listApplications() {
        return service.listApplications();
    }

    @GetMapping("/applications/{id}")
    @PreAuthorize("hasAnyAuthority('IVS_READ','IVS_FINANCE_READ')")
    public FinanceApi.FinanceApplicationView getApplication(@PathVariable("id") UUID id) {
        return service.getApplication(id);
    }

    @PostMapping("/applications")
    @PreAuthorize("hasAnyAuthority('IVS_WRITE','IVS_FINANCE_READ')")
    public FinanceApi.FinanceApplicationView submit(@RequestBody FinanceApi.SubmitFinanceApplicationCommand command) {
        return service.submitApplication(command);
    }

    @PostMapping("/applications/{id}/refresh")
    @PreAuthorize("hasAnyAuthority('IVS_WRITE','IVS_FINANCE_READ')")
    public FinanceApi.FinanceApplicationView refresh(@PathVariable("id") UUID id) {
        return service.refreshApplication(id);
    }

    @PutMapping("/applications/{id}")
    @PreAuthorize("hasAnyAuthority('IVS_WRITE','IVS_FINANCE_READ')")
    public FinanceApi.FinanceApplicationView update(@PathVariable("id") UUID id,
                                                    @RequestBody FinanceApi.UpdateFinanceApplicationCommand command) {
        return service.updateApplication(id, command);
    }

    @PostMapping("/applications/{id}/cancel")
    @PreAuthorize("hasAnyAuthority('IVS_WRITE','IVS_FINANCE_READ')")
    public FinanceApi.FinanceApplicationView cancel(@PathVariable("id") UUID id,
                                                    @RequestBody FinanceApi.CancelFinanceApplicationCommand command) {
        return service.cancelApplication(id, command);
    }

    @GetMapping("/events")
    @PreAuthorize("hasAnyAuthority('IVS_READ','IVS_FINANCE_READ')")
    public List<FinanceApi.FinanceEventView> events() {
        return service.listEvents();
    }

    @GetMapping("/exceptions")
    @PreAuthorize("hasAnyAuthority('IVS_READ','IVS_FINANCE_READ')")
    public List<FinanceApi.FinanceExceptionView> exceptions(@RequestParam(required = false) String status) {
        return service.listExceptions(status);
    }

    @PostMapping("/exceptions/{id}/resolve")
    @PreAuthorize("hasAnyAuthority('IVS_WRITE','IVS_FINANCE_READ')")
    public FinanceApi.FinanceExceptionView resolve(@PathVariable("id") UUID id,
                                                   @RequestBody FinanceApi.ResolveExceptionCommand command) {
        UUID operatorId = actors.current().map(actor -> actor.userId()).orElse(null);
        return service.resolveException(id, command, operatorId);
    }

    @PostMapping("/poll")
    @PreAuthorize("hasAnyAuthority('IVS_WRITE','IVS_FINANCE_READ')")
    public FinanceApi.FinancePollResultView poll() {
        return service.pollOnce();
    }

    @PostMapping("/reconcile")
    @PreAuthorize("hasAnyAuthority('IVS_WRITE','IVS_FINANCE_READ')")
    public FinanceApi.FinancePollResultView reconcile() {
        return service.reconcileApplications();
    }
}
