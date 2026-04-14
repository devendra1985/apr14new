package com.barclays.bpns.idtransformation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.*;
import org.drools.decisiontable.SpreadsheetCompiler;
import org.kie.api.KieBase;
import org.kie.api.io.ResourceType;
import org.kie.api.runtime.KieSession;
import org.kie.internal.io.ResourceFactory;
import org.kie.internal.utils.KieHelper;

/**
 * POC: Drools field nullification using Excel Decision Table.
 *
 * 3 files only:
 *   1. field-nullification.xlsx  → Excel with y/n rules (edit this, zero Java changes)
 *   2. sample-cjson.json         → input CJSON
 *   3. This class                → reads Excel + CJSON, fires rules, returns cleaned CJSON
 */
public class DroolsNullificationPOC {

    private static final String BASE = "/cartridges/VISA/VISABA/nullification/";

    // ── Drools fact ─────────────────────────────────────────────────────
    public static class NullifyFact {
        private final String countryCurrency;
        private final Map<String, Object> cjson;

        public NullifyFact(String countryCurrency, Map<String, Object> cjson) {
            this.countryCurrency = countryCurrency;
            this.cjson = cjson;
        }

        public String getCountryCurrency() { return countryCurrency; }
        public Map<String, Object> getCjson() { return cjson; }

        @SuppressWarnings("unchecked")
        public void nullifyIfMarked(String field, String marker) {
            if (!"y".equalsIgnoreCase(marker)) return;
            Map<String, Object> pd = (Map<String, Object>) cjson.get("paymentData");
            if (pd == null) return;
            List<Object> txList = (List<Object>) pd.get("txInf");
            if (txList == null || txList.isEmpty()) return;
            Map<String, Object> tx = (Map<String, Object>) txList.get(0);
            tx.remove(field);
        }
    }

    // ── Main ────────────────────────────────────────────────────────────
    public static void main(String[] args) throws Exception {
        System.out.println("=".repeat(70));
        System.out.println("DROOLS FIELD NULLIFICATION POC");
        System.out.println("=".repeat(70));

        // 1. Load rules from Excel
        KieBase kieBase = loadExcel(BASE + "field-nullification.xlsx");

        // 2. Read CJSON from file
        ObjectMapper mapper = new ObjectMapper();
        Map<String, Object> cjson;
        try (InputStream is = DroolsNullificationPOC.class.getResourceAsStream(BASE + "sample-cjson.json")) {
            cjson = mapper.readValue(is, new TypeReference<>() {});
        }

        // 3. Derive country_currency from CJSON
        @SuppressWarnings("unchecked")
        Map<String, Object> header = (Map<String, Object>) cjson.get("header");
        String key = header.get("country") + "_" + header.get("currency");

        System.out.println("\nDerived country_currency from CJSON: " + key);
        print("BEFORE", cjson);

        // 4. Fire rules → fields marked Y in Excel are removed from CJSON
        KieSession session = kieBase.newKieSession();
        session.insert(new NullifyFact(key, cjson));
        session.fireAllRules();
        session.dispose();

        print("AFTER ", cjson);
        System.out.println("\nFINAL CJSON:\n" + mapper.writerWithDefaultPrettyPrinter().writeValueAsString(cjson));
        System.out.println("\n" + "=".repeat(70));
    }

    // ── Load rules from Excel ───────────────────────────────────────────
    static KieBase loadExcel(String classpathPath) throws Exception {
        String drl;
        try (InputStream is = DroolsNullificationPOC.class.getResourceAsStream(classpathPath)) {
            drl = new SpreadsheetCompiler().compile(is, org.drools.decisiontable.InputType.XLS);
        }
        var res = ResourceFactory.newByteArrayResource(drl.getBytes());
        res.setSourcePath("com/barclays/bpns/idtransformation/nullify.drl");
        return new KieHelper().addResource(res, ResourceType.DRL).build();
    }

    // ── Print helpers ───────────────────────────────────────────────────
    @SuppressWarnings("unchecked")
    static void print(String label, Map<String, Object> cjson) {
        Map<String, Object> tx = (Map<String, Object>)
                ((List<?>) ((Map<?, ?>) cjson.get("paymentData")).get("txInf")).get(0);
        System.out.printf("  %s: businessApplicationId=%-10s endToEndId=%-12s purposeOfPayment=%-10s instrId=%s%n",
                label, val(tx, "businessApplicationId"), val(tx, "endToEndId"),
                val(tx, "purposeOfPayment"), val(tx, "instrId"));
    }

    static String val(Map<String, Object> tx, String key) {
        return tx.containsKey(key) ? String.valueOf(tx.get(key)) : "<REMOVED>";
    }
}
