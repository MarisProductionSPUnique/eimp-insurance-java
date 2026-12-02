package com.uniq.eimp;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class AccessHubAuthorizationTest {
 @Test void customerAccessRecheckedAndRevoked(){
  var hub=mock(AccessHubClient.class);var c=new CustomerController(hub);var req=new MockHttpServletRequest();
  var i=new AccessHubClient.Identity(5L,"eimp_user01","Training Customer","demo@example.test","CUSTOMER");
  when(hub.login("demo@example.test","password","CUSTOMER")).thenReturn(i);
  assertEquals("EIMP-AH-5",c.login(new CustomerController.Login("demo@example.test","password"),req).customerId());
  when(hub.allowed(i)).thenReturn(true,false);
  assertEquals("EIMP-AH-5",c.me(req).customerId());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->c.me(req)).getStatusCode().value());
  assertEquals(401,assertThrows(ResponseStatusException.class,()->c.me(req)).getStatusCode().value());
 }
 @Test void localRegistrationDisabled(){
  var c=new CustomerController(mock(AccessHubClient.class));
  assertEquals(403,assertThrows(ResponseStatusException.class,c::register).getStatusCode().value());
 }
 @Test void underwriterRoleRechecked(){
  var hub=mock(AccessHubClient.class);var e=new EmployeeController(hub);var req=new MockHttpServletRequest();
  var i=new AccessHubClient.Identity(8L,"uw","Training Employee","uw@example.test","UNDERWRITER");
  when(hub.login("uw","password","UNDERWRITER")).thenReturn(i);
  e.login(new EmployeeController.Login("uw","password"),req);
  when(hub.allowed(i)).thenReturn(false);
  assertEquals(403,assertThrows(ResponseStatusException.class,()->e.me(req)).getStatusCode().value());
 }
 @Test void claimsOfficerCannotUnderwriteAndRevokedAccessEndsSession(){
  var hub=mock(AccessHubClient.class);
  var controller=new EmployeeController(hub);
  var request=new MockHttpServletRequest();
  var officer=new AccessHubClient.Identity(9L,"claims","Claims Officer","claims@example.test","CLAIMS_OFFICER");
  when(hub.login("claims","password","CLAIMS_OFFICER")).thenReturn(officer);
  when(hub.allowed(officer)).thenReturn(true,false);
  assertEquals("CLAIMS_OFFICER",controller.claimsLogin(new EmployeeController.Login("claims","password"),request).role());
  assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.me(request)).getStatusCode().value());
  assertEquals(officer,controller.requireRole(request,"CLAIMS_OFFICER"));
  assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.requireRole(request,"CLAIMS_OFFICER")).getStatusCode().value());
  assertEquals(401,assertThrows(ResponseStatusException.class,()->controller.requireRole(request,"CLAIMS_OFFICER")).getStatusCode().value());
 }
 @Test void oldSessionsDeniedAndClaimsRoleNotImplicit(){
  var hub=mock(AccessHubClient.class);var c=new CustomerController(hub);var e=new EmployeeController(hub);
  var req=new MockHttpServletRequest();req.getSession().setAttribute("customerEmail","demo@example.test");req.getSession().setAttribute("employeeRole","UNDERWRITER");
  assertEquals(401,assertThrows(ResponseStatusException.class,()->c.me(req)).getStatusCode().value());
  assertEquals(401,assertThrows(ResponseStatusException.class,()->e.me(req)).getStatusCode().value());
  var claims=new ClaimController(mock(PolicyController.class),c,e);
  assertEquals(403,assertThrows(ResponseStatusException.class,()->claims.employeeList(req)).getStatusCode().value());
 }
}
