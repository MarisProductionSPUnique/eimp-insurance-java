package com.uniq.eimp;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
class SupportPermissionsTest {
 @Test void anonymousDenied(){assertThrows(ResponseStatusException.class,()->SupportPermissions.read(new MockHttpServletRequest(),"EIMP_SUPPORT"));}
 @Test void oldSharedSessionDenied(){var r=new MockHttpServletRequest();r.getSession().setAttribute("supportExpiry",java.time.Instant.now().plusSeconds(300));assertFalse(SupportController.authorized(r,"EIMP_SUPPORT"));}
 @Test void expiredDenied(){var r=new MockHttpServletRequest();var s=r.getSession();s.setAttribute("supportExpiry",java.time.Instant.EPOCH);s.setAttribute("supportUser",1L);s.setAttribute("supportRole","L2_SUPPORT");assertFalse(SupportController.authorized(r,"AUTOSYS"));}
}
