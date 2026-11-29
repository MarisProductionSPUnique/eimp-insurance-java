package com.uniq.eimp;
import jakarta.servlet.http.*;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/employees")
public class EmployeeController {
 public record Login(String username,String password){}
 public record Employee(String username,String role){}
 private final AccessHubClient hub;
 public EmployeeController(AccessHubClient hub){this.hub=hub;}
 @PostMapping("/login") public Employee login(@RequestBody Login input,HttpServletRequest request){
  var i=hub.login(input.username(),input.password(),"UNDERWRITER");
  var old=request.getSession(false);if(old!=null)old.invalidate();
  var s=request.getSession(true);s.setMaxInactiveInterval(900);s.setAttribute("eimpEmployee",i);s.setAttribute("eimpEmployeeExpiry",Instant.now().plusSeconds(3600));
  return new Employee(i.username(),i.role());
 }
 @GetMapping("/me") public Employee me(HttpServletRequest request){
  var s=request.getSession(false);
  if(s==null||!(s.getAttribute("eimpEmployee") instanceof AccessHubClient.Identity i)||!"UNDERWRITER".equals(i.role())||!(s.getAttribute("eimpEmployeeExpiry") instanceof Instant e)||!e.isAfter(Instant.now()))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  if(!hub.allowed(i)){s.invalidate();throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Access inactive");}
  return new Employee(i.username(),i.role());
 }
 @PostMapping("/logout") @ResponseStatus(HttpStatus.NO_CONTENT) public void logout(HttpServletRequest request){var s=request.getSession(false);if(s!=null)s.invalidate();}
}
