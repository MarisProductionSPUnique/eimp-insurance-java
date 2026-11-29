package com.uniq.eimp;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
final class SupportPermissions {
 static void read(HttpServletRequest r,String app){
  if(!SupportController.authorized(r,app))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
 }
 static void write(HttpServletRequest r,String app){
  read(r,app);
  if(!Set.of("L2_SUPPORT","L3_SUPPORT").contains(r.getSession(false).getAttribute("supportRole")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  if(!"1".equals(r.getHeader("X-Support-Action")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  String site=r.getHeader("Sec-Fetch-Site");
  if(site!=null&&!Set.of("same-origin","none").contains(site))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
 }
}
