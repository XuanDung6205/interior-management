package org.example.eshop.commerce.integration;
import org.example.eshop.commerce.integration.CommerceRuntimeService.RuntimeInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
/** Exposes only an isolation flag, never a database name or credentials. */
@RestController
public class CommerceRuntimeController {
    private final CommerceRuntimeService runtime;
    public CommerceRuntimeController(CommerceRuntimeService runtime){this.runtime=runtime;}
    @GetMapping("/api/commerce/runtime") public RuntimeInfo runtime(){
        return runtime.runtime();
    }
}
