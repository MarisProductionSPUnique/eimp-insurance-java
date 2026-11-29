package com.uniq.eimp;
import java.time.Instant;
import java.util.*;
import jakarta.servlet.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/support/directory")
public class SupportDirectoryController {
 static boolean authorized(HttpServletRequest r){
  var s=r.getSession(false);
  return s!=null&&s.getAttribute("directoryExpiry") instanceof Instant expiry&&Instant.now().isBefore(expiry)&&s.getAttribute("directoryUser") instanceof Long id&&s.getAttribute("directoryRole") instanceof String role&&SupportHubClient.allowed("SUPPORT_DASHBOARD",role,id);
 }
 public record Login(String username,String password,String role){}
 @PostMapping(value="/login",consumes="application/json") public Map<String,Boolean> login(@RequestBody Login input,HttpServletRequest r){
  if(input.role()==null||!SupportHubClient.ROLES.contains(input.role()))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  long id=SupportHubClient.login("SUPPORT_DASHBOARD",input.role(),input.username(),input.password());
  var s=r.getSession(true);r.changeSessionId();s.setAttribute("directoryExpiry",Instant.now().plusSeconds(1800));s.setAttribute("directoryUser",id);s.setAttribute("directoryRole",input.role());
  return Map.of("authenticated",true);
 }
 @GetMapping("/session") public ResponseEntity<Map<String,Object>> session(HttpServletRequest r){
  if(!authorized(r))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("authenticated",true,"role",r.getSession(false).getAttribute("directoryRole")));
 }
 @PostMapping(value="/logout",consumes="application/json") public Map<String,Boolean> logout(HttpServletRequest r){
  var s=r.getSession(false);if(s!=null)for(String k:List.of("directoryExpiry","directoryUser","directoryRole"))s.removeAttribute(k);
  return Map.of("authenticated",false);
 }
}
