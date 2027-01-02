# Analyzer methods when upgrading

After this change, applying an analyzer's mapping links a method to every test
the analyzer runs. All analyzers of one model share the method. It is named
after the model in the analyzer's profile, and its results can have reporting
ranges of their own. If the laboratory already has a method with the model's
name, that method is used and stays the laboratory's own.

The upgrade changes no method and no link. Analyzers set up before it have no
method until their mapping is applied again. For each of them:

1. Check that the analyzer's Bridge is running. The model is read from the
   Bridge once and then saved. If the Bridge cannot be read, the mapping is
   still applied, but without a method; apply it again later.
2. Open the analyzer's mapping and select **Apply and retry held results**, even
   if nothing in the mapping changed. This also retries the analyzer's held
   results, so do it when someone can review them.
3. Check the test's Methods section in the test catalog. The method is listed
   there and is not the default. Set it as the default if the laboratory wants
   it to be.

A test's method list in result entry is limited only by the methods that users
linked. A test with analyzer methods alone still offers every active method,
except the methods of analyzers that do not run the test.

A method that OpenELIS made for an analyzer cannot be renamed, deleted or turned
off by hand. Its link to a test can be removed once no analyzer in use runs the
test. A profile that names no model brings no method.
