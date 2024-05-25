import org.json.JSONObject;
public class Test {
    public static void main(String args[]){
       JSONObject jo = new JSONObject("{ \"abc\" : \"def\" }");
       DEBUGGER_TEXT_FILE.println(jo.toString());
    }
}
