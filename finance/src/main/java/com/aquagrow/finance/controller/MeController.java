package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.MeResponse;
import com.aquagrow.finance.security.Caller;
import com.aquagrow.finance.security.CallerContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me")
public class MeController {

    @GetMapping
    public MeResponse me() {
        Caller caller = CallerContext.require();
        return new MeResponse(caller.tenantId(), caller.isBranch());
    }
}
