package com.uniq.eimp;
import java.time.Instant;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import jakarta.servlet.http.HttpServletRequest;
@RestController
@RequestMapping("/api/customers")
public class CustomerController {
 record Login(String email,String password){}
 record Profile(String customerId,String name,String email){}
 private final AccessHubClient hub;
 public CustomerController(AccessHubClient hub){this.hub=hub;}
 @PostMapping("/register") public void register(){throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Use AccessHub onboarding");}
 @PostMapping("/login") public Profile login(@RequestBody Login input,HttpServletRequest request){
  var i=hub.login(input.email(),input.password(),"CUSTOMER");
  var old=request.getSession(false);if(old!=null)old.invalidate();
  var s=request.getSession(true);s.setMaxInactiveInterval(900);
  s.setAttribute("eimpCustomer",i);s.setAttribute("eimpCustomerExpiry",Instant.now().plusSeconds(3600));
  return profile(i);
 }
 private Profile profile(AccessHubClient.Identity i){return new Profile("EIMP-AH-"+i.id(),i.name(),i.email());}
 @GetMapping("/me") public Profile me(HttpServletRequest request){return profile(requireCustomer(request));}
 AccessHubClient.Identity requireCustomer(HttpServletRequest request){
  var s=request.getSession(false);
  if(s==null||!(s.getAttribute("eimpCustomer") instanceof AccessHubClient.Identity i)||!"CUSTOMER".equals(i.role())||!(s.getAttribute("eimpCustomerExpiry") instanceof Instant e)||!e.isAfter(Instant.now()))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  if(!hub.allowed(i)){s.invalidate();throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Access inactive");}
  return i;
 }
 @PostMapping("/logout") @ResponseStatus(HttpStatus.NO_CONTENT) public void logout(HttpServletRequest request){var s=request.getSession(false);if(s!=null)s.invalidate();}
}
