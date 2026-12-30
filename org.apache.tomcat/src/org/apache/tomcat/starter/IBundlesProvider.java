/*
 * Copyright (C) 2026 Servoy BV
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.tomcat.starter;

import java.util.List;

import org.osgi.framework.Bundle;

/**
 * Extension point interface that supplies the bundles whose META-INF/web-fragment.xml is read
 * when a context of the Developer Tomcat is configured (the equivalent of the absolute-ordering of a WAR web.xml).
 * @author jcompagner
 */
public interface IBundlesProvider
{
	static final String EXTENSION_ID = "org.apache.tomcat.bundlesprovider";

	/**
	 * @param context the context path that is being configured ("" for ROOT)
	 * @return the bundles whose META-INF/web-fragment.xml must be read for this context, in
	 *         absolute-ordering order; null or empty for none. The bundle is also the class loader
	 *         of the classes that its fragment names (Bundle.loadClass).
	 */
	List<Bundle> getAbsoluteOrderingBundles(String context);
}
