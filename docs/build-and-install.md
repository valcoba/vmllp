# Build and install vMLLP step by step

You build the adapter file on your own computer and import it into your tenant. No SAP login is
needed for the build; Maven downloads the SAP libraries under SAP's own license terms.

## 1. Install the tools

| Tool | Check | Expected |
|---|---|---|
| JDK 17 or later (a JRE is not enough) | `javac -version` | `javac 17` or higher |
| Maven | `mvn -version` | also shows the JDK that Maven uses |
| Git | `git --version` | any version |
| Python 3, only for `build.sh` and the test server | `python3 --version` | 3.8 or higher |

- macOS with Homebrew: `brew install openjdk@17 maven git`, then follow the hint about `PATH`.
- Windows and Linux: any OpenJDK distribution, for example SapMachine, Temurin or Corretto.

The computer needs internet access to Maven Central for the first build.

## 2. Get the source code

    git clone https://github.com/valcoba/vmllp.git vmllp
    cd vmllp

Without Git, download the ZIP file from the GitHub page (*Code > Download ZIP*) and unpack it.

## 3. Build

**macOS and Linux** – builds, tests and checks both variants:

    ./build.sh

**Windows, or if you need one variant only:**

    mvn clean install -P camel3
    mvn clean install -P camel4

Every run deletes the result of the previous one, so copy the file before you build the other variant.

| Tenant runtime | `build.sh` | Maven only (named after the project folder) |
|---|---|---|
| Camel 3.14 | `dist/vMLLP-camel3.esa` | `target/build/vmllp.esa` |
| Camel 4 | `dist/vMLLP-camel4.jar` | `target/build/vmllp.jar` |

The build was successful if Maven ends with `BUILD SUCCESS`; `build.sh` lists both files.
Messages such as *"Unable to retrieve API Factory"* during the tests are normal, because the tests
run outside a tenant.

## 4. Import the adapter into the tenant

Not sure which variant you need? Start with the `.jar`. If its deployment fails with *"The integration
adapter is not compatible with the selected runtime profile"*, delete the artifact and use the `.esa`.

1. In SAP Integration Suite, open *Design > Integrations and APIs* and create or open a package.
2. Switch the package to *Edit*, open *Artifacts* and add an *Integration Adapter*.
3. Select the file you built and save.
4. Open the menu *Actions* of the adapter and choose *Deploy*.
5. Under *Monitor > Integrations and APIs*, wait until the adapter has the status *Started*.

### Update to a new version

The tenant does not overwrite an adapter (*"Integration adapter with the ID ... already exists"*):

1. Switch the package to *Edit* and delete the adapter *vMLLP*. Integration flows stay in the package.
2. Add the new file as described above and deploy it.
3. Open your integration flows, check the vMLLP channel for new settings, and deploy them again.

## 5. Send a first message

Use synthetic data only.

1. Import [`examples/vMLLP-basic-flow.zip`](../examples/vMLLP-basic-flow.zip) into the package as an
   *Integration Flow*. It sends one test message each time it is deployed.
2. Create a certificate for the test server, then start the server:

       tools/make_test_cert.sh hl7test
       python3 tools/mllp_test_server.py --tls-cert test-tls/hl7test.cer --tls-key test-tls/hl7test.key

   The certificate script needs a Unix shell and OpenSSL; on Windows, use WSL or Git Bash.
3. Add `test-tls/hl7test.cer` to the tenant keystore (*Monitor > Integrations and APIs > Keystore >
   Add > Certificate*). Never upload or share the `.key` file.
4. In the SAP Cloud Connector, add a mapping under *Cloud To On-Premises > Access Control*:

   | Field | Value |
   |---|---|
   | Back-end type | Non-SAP System |
   | Protocol | TCP (not TCP TLS, the adapter encrypts by itself) |
   | Internal host and port | `localhost` / `2575`, if both run on the same computer |
   | Virtual host and port | `hl7test` / `2575` |

5. If your Cloud Connector has a location ID, enter it in the vMLLP channel of the flow.
6. Deploy the flow. The test server prints the message, and the message monitor shows *Completed*.

To test a rejection, start the server with `--code AE`: the message must end as *Failed*.

## If something goes wrong

| Message | Cause |
|---|---|
| `release version 17 not supported` | Maven uses an older JDK; check `mvn -version` and `JAVA_HOME` |
| `No compiler is provided in this environment` | Only a JRE is installed; install a JDK |
| Could not resolve dependencies | No access to Maven Central, often because of a company proxy |
| TLS handshake failed | Certificate missing in the keystore, or not issued for the host in *Address* |
| Hints about the location ID | Location ID missing or wrong, or the Cloud Connector is not connected |
| *Discarded* entry next to the test run | Seen with the run-once timer; no message is sent by it |

Please open a GitHub issue if you get stuck. **Never post real HL7 messages, patient data or
credentials.**
